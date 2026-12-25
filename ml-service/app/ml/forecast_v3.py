"""The v3 forecast: XGBoost models that correct the storm's own motion and the GFS weather model.

`history` models only use the storm's past. `gfs` models also use the weather around it, and take the
history models' output as an input. `final` models (3.1.0) correct the mean of that forecast and the storm movement in
GFS and ECMWF's AIFS and IFS. The `label` models of `expert` (3.2.0) also see the hurricane models and give the chances
of strengthen / hold / weaken. The file holds wind models too, but they missed their pass mark, so they are not used. All of them return changes over 24 hours: km east, km north, and knots.
"""

import math
from dataclasses import dataclass, field
from typing import Any

import numpy as np

from app.ml.ecmwf import ecmwf_features
from app.ml import hurricane_models
from app.ml.features_v3 import KM, gfs_features, history_features, move

HOURS = 24
GFS_SHARE = 0.7  # starting point of the track: this much of GFS's storm movement, the rest from `history`
TARGETS = ("x", "y", "wind")

FACTOR_BY_PREFIX = (  # the first match counts
    ("wind_d", "wind_trend"), ("wind_age", "current_wind"), ("wind_max", "current_wind"), ("wind", "current_wind"),
    ("pres_d", "pressure_trend"), ("pres", "current_pressure"),
    ("season_", "season"), ("hour", "season"),
    ("vx", "movement"), ("vy", "movement"), ("ax", "movement"), ("ay", "movement"), ("speed", "movement"),
    ("poleward", "movement"),
    ("lat", "position"), ("abs_lat", "position"), ("lon", "position"), ("age_h", "position"),
    ("coast", "position"), ("sst", "position"),
)


FACTORS = ("baseline", "current_wind", "wind_trend", "current_pressure", "pressure_trend", "position", "movement",
           "season", "own_history", "weather")
ASSUMED_WIND = 35.0  # the same as v2, when no wind was reported in the last 24 hours
RANGE = "0.7"


def factor_of(name: str) -> str:
    if name in ("hx", "hy", "hw"):
        return "own_history"
    return next((f for p, f in FACTOR_BY_PREFIX if name.startswith(p)), "weather")


def with_history(features: dict[str, Any], hx: Any, hy: Any, hw: Any) -> dict[str, Any]:
    """Adds the history forecast and its differences to GFS. Works on numbers and on table columns."""
    f = dict(features)
    f["hx"], f["hy"], f["hw"] = hx, hy, hw
    f["g_h_x"], f["g_h_y"] = f["gfs_dx24"] - hx, f["gfs_dy24"] - hy
    f["s_h_x"], f["s_h_y"] = f["steer_dx"] - hx, f["steer_dy"] - hy
    f["g12x"], f["g12y"] = f["gfs_dx12"] - 12 * f["vx"], f["gfs_dy12"] - 12 * f["vy"]
    return f


def track_start(f: dict[str, Any]) -> tuple[Any, Any]:
    gx = np.where(np.isnan(f["gfs_dx24"]), f["hx"], f["gfs_dx24"])
    gy = np.where(np.isnan(f["gfs_dy24"]), f["hy"], f["gfs_dy24"])
    return GFS_SHARE * gx + (1 - GFS_SHARE) * f["hx"], GFS_SHARE * gy + (1 - GFS_SHARE) * f["hy"]


def has_ecmwf(f: dict[str, Any]) -> Any:
    return ~(np.isnan(f["aifs_dx24"]) & np.isnan(f["ifs_dx24"]))


def with_first_forecast(features: dict[str, Any], x: Any, y: Any, wind: Any) -> dict[str, Any]:
    """Adds the forecast of the `gfs` models and how ECMWF differs from it."""
    f = dict(features) | {"v3x": x, "v3y": y, "v3w": wind}
    for model in ("aifs", "ifs"):
        for c in "xy":
            f[f"{model}_v3{c}"] = f[f"{model}_d{c}24"] - f[f"v3{c}"]
    return f


def weather_mean(f: dict[str, Any], c: str) -> Any:
    """Mean storm movement of the weather models that have one. At least one is needed."""
    moves = np.stack([np.asarray(f[f"{m}_d{c}24"], float) for m in ("gfs", "aifs", "ifs")])
    known = ~np.isnan(moves)
    return np.where(known, moves, 0).sum(0) / np.maximum(1, known.sum(0))


@dataclass
class ForecastModels:
    """Boosters by name, the order of their inputs, and the scale of the error ranges."""

    history_inputs: list[str]
    gfs_inputs: list[str]
    history: dict[str, Any]
    gfs: dict[str, list[Any]]
    spread: dict[str, Any] = field(default_factory=dict)  # models of the expected error
    ranges: dict[str, dict[str, float]] = field(default_factory=dict)
    version: str = "3.0.0"
    final_inputs: tuple[str, ...] = ()
    final: Any = None  # boosters by name, trained with ECMWF data
    expert_inputs: tuple[str, ...] = ()
    expert: Any = None  # boosters by name, trained with the hurricane models too. Only "label" is served
    sure: float = 0.0  # a label is only given when its chance is at least this

    @staticmethod
    def _split(models: list[Any], inputs: list[str], f: dict[str, float]) -> dict[str, float]:
        """The mean output of the models, split exactly over the factors (TreeSHAP)."""
        import xgboost as xgb

        x = xgb.DMatrix(np.array([[f[c] for c in inputs]], np.float32), feature_names=inputs)
        parts = np.mean([m.predict(x, pred_contribs=True)[0] for m in models], axis=0)
        out = dict.fromkeys(FACTORS, 0.0)
        for name, value in zip([*inputs, None], parts, strict=True):
            out["baseline" if name is None else factor_of(name)] += float(value)
        return out

    def _label(
        self, f: dict[str, float], change: float, aids: dict[tuple[str, int], float], wind: float
    ) -> dict[str, Any]:
        import xgboost as xgb

        inputs = list(self.expert_inputs)
        f = f | hurricane_models.aid_features(aids, wind)
        x = xgb.DMatrix(np.array([[f[c] for c in inputs]], np.float32), feature_names=inputs)
        chances = np.mean([m.predict(x)[0] for m in self.expert["label"]], axis=0).tolist()
        best = int(np.argmax(chances))
        sure = chances[best] >= self.sure
        return {
            "name": hurricane_models.LABELS[best], "sure": sure,
            "chances": {n: round(c, 3) for n, c in zip(hurricane_models.LABELS, chances, strict=True)},
            "reasons": [] if sure else hurricane_models.reasons(chances, change, aids, wind),
            "hurricane_models_used": len({a for a, _ in aids}),
        }

    def predict(
        self, observations: list[dict[str, Any]], patch: np.ndarray | None, pressure: np.ndarray | None = None,
        aids: dict[tuple[str, int], float] | None = None,
    ) -> dict[str, Any]:
        """`observations` are sorted by time. `patch` holds the GFS fields around the storm and `pressure` the
        ECMWF ones. `aids` holds the winds of the hurricane models. Each can be None."""
        import xgboost as xgb

        f = history_features(observations)
        lat, lon = f["lat"], float(observations[-1]["longitude"])
        wind = ASSUMED_WIND if math.isnan(f["wind"]) else f["wind"]
        x = self._split([self.history["x"]], self.history_inputs, f)
        y = self._split([self.history["y"]], self.history_inputs, f)
        w = self._split([self.history["wind"]], self.history_inputs, f)
        for part, speed in ((x, f["vx"]), (y, f["vy"])):
            for k in part:
                part[k] *= 100
            part["movement"] += speed * HOURS
        kind, label = "HistoryOnly", None
        ranges = {"track_km": self.ranges["history_track"][RANGE], "wind_kts": self.ranges["history_wind"][RANGE]}

        if patch is not None:
            hx, hy = sum(x.values()), sum(y.values())
            f = with_history(f | gfs_features(patch, lat, lon, f["vx"], f["vy"]), hx, hy, sum(w.values()))
            for part, name, own in ((x, "x", hx), (y, "y", hy)):
                new = self._split(self.gfs[name], self.gfs_inputs, f)
                gfs = f[f"gfs_d{name}24"]
                share = 0.0 if math.isnan(gfs) else GFS_SHARE
                for k in part:
                    part[k] = part[k] * (1 - share) + new[k] * 100
                part["weather"] += share * gfs if share else 0.0
            w = self._split(self.gfs["wind"], self.gfs_inputs, f)
            kind, stage, inputs = "GfsCorrected", "", self.gfs_inputs
            if self.final and pressure is not None:
                f |= ecmwf_features(pressure, lat, lon, f["vx"], f["vy"])
                if has_ecmwf(f):
                    kind, stage, inputs = "MultiWeather", "final_", list(self.final_inputs)
                    f = with_first_forecast(f, sum(x.values()), sum(y.values()), sum(w.values()))
                    for part, name in ((x, "x"), (y, "y")):
                        new = self._split(self.final[name], inputs, f)
                        for k in part:
                            part[k] = 0.5 * part[k] + 100 * new[k]
                        part["weather"] += 0.5 * float(weather_mean(f, name))
                    new = self._split(self.final["wind"], inputs, f)
                    for k in w:
                        w[k] += new[k]
                    if self.expert and not math.isnan(f["wind"]):
                        label = self._label(f, sum(w.values()), aids or {}, wind)
            row = xgb.DMatrix(np.array([[f[c] for c in inputs]], np.float32), feature_names=inputs)
            ranges = {
                f"{name}_{unit}": float(np.exp(self.spread[stage + name].predict(row)[0])) * self.ranges[stage + name][RANGE]
                for name, unit in (("track", "km"), ("wind", "kts"))
            }
        end = move(lat, lon, sum(x.values()), sum(y.values()))
        scale = KM * max(0.1, math.cos(math.radians(lat)))
        contributions = {
            k: {"wind_kts": round(w[k] + (wind if k == "current_wind" else 0), 4),
                "latitude_deg": round(y[k] / KM + (lat if k == "position" else 0), 6),
                "longitude_deg": round(x[k] / scale + (lon if k == "position" else 0), 6)}
            for k in FACTORS
        }
        return {
            "latitude": round(end[0], 4), "longitude": round(end[1], 4),
            "wind_kts": round(max(0.0, wind + sum(w.values())), 1),
            "kind": kind, "contributions": contributions, "ranges": {k: round(v, 1) for k, v in ranges.items()},
            "label": label,
        }
