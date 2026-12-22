// Lays picture B over A the way image editors do. Both have their colour already multiplied by alpha.
precision highp float;
uniform sampler2D uA;
uniform sampler2D uB;
uniform int uKind;
varying vec2 vUv;
const vec3 L = vec3(0.3, 0.59, 0.11);
float one(float a, float b, int k) {
  if (k == 1) return a * b;                                                     // multiply
  if (k == 2) return a + b - a * b;                                             // screen
  if (k == 3) return a < 0.5 ? 2.0 * a * b : 1.0 - 2.0 * (1.0 - a) * (1.0 - b); // overlay
  if (k == 4) return min(a, b);                                                 // darken
  if (k == 5) return max(a, b);                                                 // lighten
  if (k == 6) return a >= 1.0 ? 1.0 : b >= 1.0 ? 1.0 : min(1.0, a / (1.0 - b)); // dodge
  if (k == 7) return a >= 1.0 ? 1.0 : b <= 0.0 ? 0.0 : 1.0 - min(1.0, (1.0 - a) / b); // burn
  if (k == 8) return b < 0.5 ? 2.0 * a * b : 1.0 - 2.0 * (1.0 - a) * (1.0 - b); // hard light
  if (k == 9) return b < 0.5 ? a - (1.0 - 2.0 * b) * a * (1.0 - a) : a + (2.0 * b - 1.0) * ((a < 0.25 ? ((16.0 * a - 12.0) * a + 4.0) * a : sqrt(a)) - a); // soft light
  if (k == 10) return abs(a - b);                                               // difference
  if (k == 11) return min(1.0, a + b);                                          // add
  return b;
}
vec3 clip(vec3 c) {
  float l = dot(c, L), n = min(c.r, min(c.g, c.b)), x = max(c.r, max(c.g, c.b));
  if (n < 0.0) c = l + (c - l) * l / (l - n);
  if (x > 1.0) c = l + (c - l) * (1.0 - l) / (x - l);
  return c;
}
void main() {
  vec4 a = texture2D(uA, vUv), b = texture2D(uB, vUv);
  vec3 ca = a.a > 0.0 ? a.rgb / a.a : vec3(0.0), cb = b.a > 0.0 ? b.rgb / b.a : vec3(0.0), m;
  if (uKind == 12) m = clip(cb + dot(ca, L) - dot(cb, L));                      // colour
  else if (uKind == 13) m = clip(ca + dot(cb, L) - dot(ca, L));                 // light
  else m = vec3(one(ca.r, cb.r, uKind), one(ca.g, cb.g, uKind), one(ca.b, cb.b, uKind));
  gl_FragColor = vec4((1.0 - b.a) * a.rgb + (1.0 - a.a) * b.rgb + a.a * b.a * clamp(m, 0.0, 1.0), a.a + b.a - a.a * b.a);
}
