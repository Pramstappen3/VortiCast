"""Wind forecasts of the hurricane models (SHIPS, LGEM, HWRF, HAFS, CHIPS ...) from the public ATCF "a-deck" files."""

import math
import re
from datetime import UTC, datetime, timedelta

# Only aids that exist when a forecast is made: started from the storm's current position, or adjusted from the run
# six hours before. The official forecast (OFCL) and the raw model runs of the same hour come out later.
STATISTICAL = ("SHIP", "DSHP", "LGEM", "IVCN", "ICON", "NNIC", "NNIB")
DYNAMICAL = ("HWFI", "HMNI", "HFAI", "HFBI", "CTCI", "COTI", "AVNI", "OFCI", "AEMI", "NVGI", "UKXI", "EGRI")
CHIPS = ("CHIP", "CHP2", "CHP3", "CHP4", "CHP5", "CHP6", "CHP7")
AIDS = (*STATISTICAL, *DYNAMICAL, *CHIPS, "SHF5", "OCD5")
LEADS = (12, 24, 36, 48)
MAIN = ("DSHP", "LGEM", "HWFI", "HMNI", "HFAI", "HFBI", "CTCI", "COTI", "OFCI")
SUMMARY = ("mean24", "sd24", "n24", "chips24", "chips_sd24")
INPUTS = tuple(f"aid_{a}_{h}" for a in AIDS for h in LEADS) + tuple(f"aid_{s}" for s in SUMMARY)
PREFIX = "aid_"


def aid_winds(lines: list[str], when: datetime) -> dict[tuple[str, int], float]:
    """Knots by aid and hours ahead, from the a-deck lines of one storm."""
    cycle, out = f"{when:%Y%m%d%H}", {}
    for line in lines:
        if cycle not in line[:30]:
            continue
        p = [v.strip() for v in line.split(",", 9)]
        if len(p) < 9 or p[2] != cycle or p[4] not in AIDS or not p[5].isdigit() or not p[8].isdigit():
            continue
        if int(p[5]) in LEADS and int(p[8]) > 0:
            out.setdefault((p[4], int(p[5])), float(p[8]))
    return out


def aid_features(winds: dict[tuple[str, int], float], wind: float) -> dict[str, float]:
    """Forecast changes from the current wind. Missing aids are NaN."""
    nan = float("nan")
    f = {f"{PREFIX}{a}_{h}": winds.get((a, h), nan) - wind for a in AIDS for h in LEADS}
    main = [winds[a, 24] - wind for a in MAIN if (a, 24) in winds]
    chips = [winds[a, 24] - wind for a in CHIPS if (a, 24) in winds]
    mean = lambda v: sum(v) / len(v) if v else nan  # noqa: E731
    spread = lambda v: math.sqrt(sum((x - mean(v)) ** 2 for x in v) / len(v)) if len(v) > 2 else nan  # noqa: E731
    f |= {f"{PREFIX}{k}": v for k, v in zip(SUMMARY, (mean(main), spread(main), float(len(main)), mean(chips), spread(chips)))}
    return f


def season_files(when: datetime, lat: float, lon: float) -> tuple[list[str], int]:
    """ATCF basins that can hold the position, and the season's year."""
    if lat < 0:
        return ["sh"], (when + timedelta(days=184)).year  # southern seasons start in July
    if lon < -140 or lon > 177:
        return ["ep", "cp", "wp"], when.year
    if lon < -70:
        return ["al", "ep"], when.year
    if lon < 40:
        return ["al"], when.year
    return (["io", "wp"] if lon < 105 else ["wp"]), when.year


def _degrees(text: str) -> float:
    return (-1 if text[-1] in "SW" else 1) * int(text[:-1]) / 10


def passes_by(track: str, when: datetime, lat: float, lon: float) -> bool:
    """Whether a best-track file has the storm within one degree of the position at that time."""
    for line in track.splitlines():
        p = [v.strip() for v in line.split(",", 8)]
        if len(p) > 7 and p[2] == f"{when:%Y%m%d%H}" and p[6][:-1].isdigit() and p[7][:-1].isdigit():
            east = abs((_degrees(p[7]) - lon + 180) % 360 - 180)
            return abs(_degrees(p[6]) - lat) <= 1 and east <= 1
    return False


def track_distance(track: str, when: datetime, lat: float, lon: float) -> float:
    """Degrees between the position and the storm's nearest fix within 6 hours."""
    best = math.inf
    for line in track.splitlines():
        p = [v.strip() for v in line.split(",", 8)]
        if len(p) < 8 or not re.fullmatch(r"\d{10}", p[2]) or not p[6][:-1].isdigit() or not p[7][:-1].isdigit():
            continue
        fix = datetime.strptime(p[2], "%Y%m%d%H").replace(tzinfo=UTC)
        if abs(when - fix) <= timedelta(hours=6):
            best = min(best, math.hypot(_degrees(p[6]) - lat, (_degrees(p[7]) - lon + 180) % 360 - 180))
    return best


LABELS = ("Weaken", "Hold", "Strengthen")
LIMIT = 10.0


def reasons(chances: list[float], change: float, winds: dict[tuple[str, int], float], wind: float) -> list[str]:
    """Why a label is uncertain, in plain words. At least one reason, taken from the numbers of this forecast."""
    out = []
    low, high = sorted(range(3), key=lambda i: -chances[i])[:2]
    first, second = LABELS[low], LABELS[high]
    if 5 <= abs(change) <= 15:
        out.append(f"The expected change of {change:+.0f} kt is close to the 10 kt limit between Hold and "
                   f"{'Strengthen' if change > 0 else 'Weaken'}.")
    aids = [winds[a, 24] - wind for a in MAIN if (a, 24) in winds]
    if len(aids) > 2 and max(aids) - min(aids) >= 15:
        out.append(f"The hurricane models disagree: they expect between {min(aids):+.0f} kt and {max(aids):+.0f} kt.")
    if not winds:
        out.append("No forecast of a hurricane model was found for this storm and time.")
    if chances[low] < 0.5 or not out:
        out.append(f"Similar storms went both ways: {chances[low]:.0%} for {first} against {chances[high]:.0%} for {second}.")
    return out
