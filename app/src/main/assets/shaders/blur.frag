// One direction of a soft blur.
precision mediump float;
uniform sampler2D uSrc;
uniform vec2 uStep;
varying vec2 vUv;
void main() {
  vec3 c = texture2D(uSrc, vUv).rgb * 0.1964826;
  c += (texture2D(uSrc, vUv + uStep * 1.4117647).rgb + texture2D(uSrc, vUv - uStep * 1.4117647).rgb) * 0.2969069;
  c += (texture2D(uSrc, vUv + uStep * 3.2941177).rgb + texture2D(uSrc, vUv - uStep * 3.2941177).rgb) * 0.0944704;
  c += (texture2D(uSrc, vUv + uStep * 5.1764708).rgb + texture2D(uSrc, vUv - uStep * 5.1764708).rgb) * 0.0103814;
  gl_FragColor = vec4(c, 1.0);
}
