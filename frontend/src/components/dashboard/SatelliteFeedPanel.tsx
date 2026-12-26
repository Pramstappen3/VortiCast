import React, { useEffect, useState } from 'react';
import { Satellite } from 'lucide-react';
import { Cyclone } from '../../types/cyclone';
import { getSatelliteImages, SatelliteImage, satelliteImageUrl } from '../../services/satelliteService';
import { formatIsoDate, formatWindSpeed } from '../../utils/formatters';
import { Badge } from '../ui/Badge';
import { Card, CardContent, CardHeader } from '../ui/Card';

const CHECK_EVERY_MS = 5 * 60 * 1000;
/** Groups with at least this chance are called high confidence. Measured for this model version only. */
const HIGH_CHANCE = 0.75;
const HIGH_FOR = '4.0.0';
const SHOWN = 6;

export const SatelliteFeedPanel: React.FC<{ cyclone: Cyclone | null }> = ({ cyclone }) => {
  const [images, setImages] = useState<SatelliteImage[]>([]);
  const [failed, setFailed] = useState(false);
  const stormId = cyclone?.id;

  useEffect(() => {
    setImages([]);
    setFailed(false);
    if (!stormId) return;
    let current = true;
    const load = () =>
      getSatelliteImages(stormId)
        .then((found) => {
          if (!current) return;
          setImages(found);
          setFailed(false);
        })
        .catch(() => current && setFailed(true));
    load();
    const timer = setInterval(load, CHECK_EVERY_MS);
    return () => {
      current = false;
      clearInterval(timer);
    };
  }, [stormId]);

  if (!cyclone) return null;

  return (
    <Card>
      <CardHeader
        title="Satellite Feed & T-Number Estimates"
        subtitle="New NASA colour images are analysed automatically as they are published"
        icon={<Satellite className="h-5 w-5" />}
        action={<Badge variant="amber" size="sm">Experimental</Badge>}
      />
      <CardContent>
        {images.length === 0 ? (
          <p className="text-xs text-slate-400">
            {failed
              ? 'The satellite feed could not be loaded.'
              : 'No satellite images for this storm yet. The feed covers storms with a position from the last few days.'}
          </p>
        ) : (
          <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3">
            {images.slice(0, SHOWN).map((image) => {
              const analysis = image.latest_analysis;
              const done = analysis?.status === 'COMPLETED';
              return (
                <figure key={image.id} className="rounded-lg overflow-hidden border border-slate-800 bg-navy-950/60">
                  <img
                    src={satelliteImageUrl(image)}
                    alt={`${cyclone.name} ${image.captured_at_utc ? `seen by ${image.source.replace(/_/g, ' ')}` : 'uploaded photo'}`}
                    loading="lazy"
                    className="w-full aspect-square object-cover"
                  />
                  <figcaption className="p-2 text-[11px] text-slate-400 space-y-0.5">
                    {done && analysis.strength_group && (
                      <div className="pb-1">
                        <div className="text-sm font-bold text-slate-100">{analysis.strength_group}</div>
                        {analysis.model_version === HIGH_FOR && (analysis.group_confidence ?? 0) >= HIGH_CHANCE && (
                          <Badge variant="emerald" size="sm">High confidence</Badge>
                        )}
                        <div>
                          {Math.round((analysis.group_confidence ?? 0) * 100)}% confidence, about{' '}
                          {formatWindSpeed(Math.round(Math.max(0, analysis.storm_wind_kts ?? 0)))}
                        </div>
                      </div>
                    )}
                    <div className="flex items-baseline justify-between">
                      <span className="text-base font-bold text-cyan-300">{done ? analysis.predicted_t_number : '—'}</span>
                      <span>{done ? `${Math.round(analysis.confidence_score * 100)}% confidence` : 'Not analysed'}</span>
                    </div>
                    <div className="text-slate-300">
                      {image.captured_at_utc ? formatIsoDate(image.captured_at_utc) : 'Capture time not recorded'}
                    </div>
                    <div>{image.captured_at_utc ? image.source.replace(/_/g, ' ') : 'Uploaded photo'}</div>
                  </figcaption>
                </figure>
              );
            })}
          </div>
        )}
        <p className="mt-3 text-[11px] text-slate-500">
          Each satellite passes over a storm about once a day in daylight, so expect up to five new images a day. On
          3,714 test images like these, the strength group was right on 83%. It has high confidence
          on 71% of them, and 92% of those were right. The finer T-number was exactly right on 63%
          and within one class on 97%. The estimate combines our image models with the University of Wisconsin&apos;s
          ADT wind estimates (CIMSS) when they exist. It is not a substitute for official intensity estimates.
        </p>
      </CardContent>
    </Card>
  );
};
