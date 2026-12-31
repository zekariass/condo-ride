/** DEVELOPMENT ONLY. Drawn portraits for the sample drivers; no real person. Meron and Dawit have none, as drivers may. */
import { setSamplePhotos } from '@/api/driver-photos';

const drawn = (wall: string, skin: string, hair: string, shirt: string, more = '') =>
  `data:image/svg+xml;utf8,${encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 256 256"><rect width="256" height="256" fill="${wall}"/><path d="M34 256c4-52 42-72 94-72s90 20 94 72z" fill="${shirt}"/><rect x="106" y="150" width="44" height="50" rx="20" fill="${skin}"/><ellipse cx="128" cy="112" rx="48" ry="58" fill="${skin}"/><path d="M78 104c-4-44 20-64 50-64s54 20 50 64c-8-22-22-32-50-32s-42 10-50 32z" fill="${hair}"/><circle cx="110" cy="112" r="5" fill="#1b1b1b"/><circle cx="146" cy="112" r="5" fill="#1b1b1b"/><path d="M110 138c10 10 26 10 36 0" stroke="#1b1b1b" stroke-width="4" fill="none" stroke-linecap="round"/>${more}</svg>`,
  )}`;

export const SAMPLE_PHOTO = { abebe: 'photo-abebe', mulugeta: 'photo-mulugeta' } as const;

setSamplePhotos({
  [SAMPLE_PHOTO.abebe]: drawn('#cfe3ea', '#8d5a3b', '#1f1a17', '#2f5d8a'),
  [SAMPLE_PHOTO.mulugeta]: drawn('#e8dcc8', '#6f452c', '#3a3a3a', '#3f6b4f', '<path d="M92 142c8 34 64 34 72 0-10 14-62 14-72 0z" fill="#3a3a3a"/>'),
});
