// The finished picture on screen; see-through parts show the usual grey checks.
precision mediump float;
uniform sampler2D uSrc;
uniform vec2 uGrid;
varying vec2 vUv;
void main() {
  vec4 c = texture2D(uSrc, vUv);
  vec2 g = floor(vUv * uGrid);
  float k = mod(g.x + g.y, 2.0) < 0.5 ? 0.80 : 0.62;
  gl_FragColor = vec4(c.rgb + (1.0 - c.a) * k, 1.0);
}
