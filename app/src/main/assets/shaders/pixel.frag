// Big square pixels.
precision mediump float;
uniform sampler2D uSrc;
uniform vec2 uGrid;
varying vec2 vUv;
void main() {
  vec2 c = (floor(vUv * uGrid) + 0.5) / uGrid, s = 0.25 / uGrid;
  gl_FragColor = (texture2D(uSrc, c + s) + texture2D(uSrc, c - s) + texture2D(uSrc, c + vec2(s.x, -s.y)) + texture2D(uSrc, c + vec2(-s.x, s.y))) * 0.25;
}
