// One direction of a soft blur.
precision mediump float;
uniform sampler2D uSrc;
uniform vec2 uStep;
varying vec2 vUv;
void main() {
  vec4 c = texture2D(uSrc, vUv) * 0.1964826;
  c += (texture2D(uSrc, vUv + uStep * 1.4117647) + texture2D(uSrc, vUv - uStep * 1.4117647)) * 0.2969069;
  c += (texture2D(uSrc, vUv + uStep * 3.2941177) + texture2D(uSrc, vUv - uStep * 3.2941177)) * 0.0944704;
  c += (texture2D(uSrc, vUv + uStep * 5.1764708) + texture2D(uSrc, vUv - uStep * 5.1764708)) * 0.0103814;
  gl_FragColor = c;
}
