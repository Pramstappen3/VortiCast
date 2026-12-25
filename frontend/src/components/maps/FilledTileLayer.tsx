import { useEffect, useRef } from 'react';
import { useMap } from 'react-leaflet';
import L from 'leaflet';

interface FilledTileLayerProps {
  url: string;
  fillUrls: string[]; // The same day from other satellites, used only where the first image has no data
  attribution: string;
  opacity: number;
  maxNativeZoom: number;
  onLoading: () => void;
  onLoad: () => void;
  onError: () => void;
}

const SIZE = 256;

const loadImage = (src: string): Promise<HTMLImageElement> =>
  new Promise((resolve, reject) => {
    const image = new Image();
    image.crossOrigin = 'anonymous';
    image.onload = () => resolve(image);
    image.onerror = () => reject(new Error('The satellite image did not load'));
    image.src = src;
  });

/**
 * Clears the areas a satellite did not see. They are black in NASA's JPEG images, with slightly lighter
 * pixels at their edges, so dark pixels next to a cleared one are cleared too.
 */
const clearGaps = (data: Uint8ClampedArray) => {
  const brightness = (i: number) => Math.max(data[i], data[i + 1], data[i + 2]);
  let edge: number[] = [];
  for (let i = 0; i < data.length; i += 4) {
    if (brightness(i) < 4) {
      data[i + 3] = 0;
      edge.push(i / 4);
    }
  }
  for (let step = 0; step < 8 && edge.length > 0; step++) {
    const next: number[] = [];
    for (const p of edge) {
      const x = p % SIZE;
      for (const q of [x > 0 ? p - 1 : -1, x < SIZE - 1 ? p + 1 : -1, p - SIZE, p + SIZE]) {
        if (q >= 0 && q < SIZE * SIZE && data[q * 4 + 3] !== 0 && brightness(q * 4) < 32) {
          data[q * 4 + 3] = 0;
          next.push(q);
        }
      }
    }
    edge = next;
  }
};

/** Draws an image behind what the tile already has. Returns whether some of the tile is still empty. */
const drawBehind = (tile: CanvasRenderingContext2D, image: HTMLImageElement): boolean => {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = SIZE;
  const layer = canvas.getContext('2d', { willReadFrequently: true })!;
  layer.drawImage(image, 0, 0, SIZE, SIZE);
  // PNG images are already clear where there is no data.
  if (image.src.endsWith('.jpg')) {
    const pixels = layer.getImageData(0, 0, SIZE, SIZE);
    clearGaps(pixels.data);
    layer.putImageData(pixels, 0, 0);
  }
  tile.globalCompositeOperation = 'destination-over';
  tile.drawImage(canvas, 0, 0);
  const result = tile.getImageData(0, 0, SIZE, SIZE).data;
  for (let i = 3; i < result.length; i += 4) if (result[i] === 0) return true;
  return false;
};

/** A daily satellite layer whose gaps are filled from other satellites, or left clear so the map shows. */
export const FilledTileLayer: React.FC<FilledTileLayerProps> = (props) => {
  const { url, fillUrls, attribution, opacity, maxNativeZoom } = props;
  const map = useMap();
  const layerRef = useRef<L.GridLayer | null>(null);
  const latest = useRef(props);
  latest.current = props;
  const fills = fillUrls.join(' ');

  useEffect(() => {
    const Layer = L.GridLayer.extend({
      createTile(coords: L.Coords, done: L.DoneCallback) {
        const canvas = document.createElement('canvas');
        canvas.width = canvas.height = SIZE;
        const tile = canvas.getContext('2d', { willReadFrequently: true })!;
        const draw = async () => {
          let empty = drawBehind(tile, await loadImage(L.Util.template(url, coords)));
          for (const fill of fills.split(' ').filter(Boolean)) {
            if (!empty) break;
            // A satellite without an image for this day fills nothing.
            const image = await loadImage(L.Util.template(fill, coords)).catch(() => null);
            if (image) empty = drawBehind(tile, image);
          }
        };
        draw().then(
          () => done(undefined, canvas),
          (error: Error) => done(error, canvas)
        );
        return canvas;
      },
    }) as unknown as new (options: L.GridLayerOptions) => L.GridLayer;
    const layer = new Layer({ attribution, opacity: latest.current.opacity, maxNativeZoom, maxZoom: 18, zIndex: 200 });
    layer.on('loading', () => latest.current.onLoading());
    layer.on('load', () => latest.current.onLoad());
    layer.on('tileerror', () => latest.current.onError());
    layer.addTo(map);
    layerRef.current = layer;
    return () => {
      layer.remove();
    };
  }, [map, url, fills, attribution, maxNativeZoom]);

  useEffect(() => {
    layerRef.current?.setOpacity(opacity);
  }, [opacity]);

  return null;
};
