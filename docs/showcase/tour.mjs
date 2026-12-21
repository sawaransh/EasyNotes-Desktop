// Run node docs/showcase/tour.mjs after replacing screenshots.
// Embed the PNGs so the tour works in an isolated GitHub image.
import { readFileSync, writeFileSync } from 'node:fs'

const slides = [
  ['Your notes, side by side', 'notes-light', 'android', '#f4edfc'],
  ['A quieter view after dark', 'notes-dark', 'android-dark', '#292034'],
  ['Choose how you write', 'editor', 'android-settings', '#fcebf2'],
]
const png = name => 'data:image/png;base64,' +
  readFileSync(new URL('../' + name + '.png', import.meta.url)).toString('base64')

const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 756" role="img" aria-labelledby="title">
<title id="title">Lilac Notes on macOS and Android in light mode, dark mode and the editor</title>
<style>
  .slide {opacity:0}
  .first {opacity:1}
  @media (prefers-color-scheme:dark) and (prefers-reduced-motion:reduce) { .first {opacity:0} .second {opacity:1} }
  @media (prefers-reduced-motion:no-preference) {
    .slide {animation:tour 18s linear infinite}
    .second {animation-delay:-12s}
    .third {animation-delay:-6s}
  }
  @keyframes tour {0%,31%{opacity:1} 33.33%,97.66%{opacity:0} 100%{opacity:1}}
</style>
<defs>
  <clipPath id="mac"><rect x="48" y="112" width="807" height="600" rx="18"/></clipPath>
  <clipPath id="phone"><rect x="892" y="123" width="260" height="578" rx="29"/></clipPath>
</defs>
${slides.map(([heading, mac, phone, color], i) => `<g class="slide ${['first','second','third'][i]}">
  <rect width="1200" height="756" rx="46" fill="${color}"/>
  <text x="600" y="72" fill="${i === 1 ? '#e4ceff' : '#4d2d72'}" text-anchor="middle" font-family="Inter,Arial,sans-serif" font-size="40" font-weight="700" letter-spacing="-1">${heading}</text>
  <rect x="44" y="108" width="815" height="608" rx="22" fill="#9b88af"/>
  <image x="48" y="112" width="807" height="600" clip-path="url(#mac)" href="${png(mac)}"/>
  <rect x="884" y="115" width="276" height="594" rx="37" fill="#1f172a" stroke="#a994bd" stroke-width="2"/>
  <image x="892" y="123" width="260" height="578" clip-path="url(#phone)" href="${png(phone)}"/>
</g>`).join('\n')}
</svg>\n`
writeFileSync(new URL('tour.svg', import.meta.url), svg)
