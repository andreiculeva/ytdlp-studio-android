// From picture A to picture B. p runs 0..1; vUv has its origin at the bottom left.
precision highp float;
uniform sampler2D uA;
uniform sampler2D uB;
uniform float p;
uniform int uKind;
uniform float uAspect;
varying vec2 vUv;
float noise(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }
float smooth2(vec2 v) {
  vec2 i = floor(v), f = fract(v); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(noise(i), noise(i + vec2(1.0, 0.0)), f.x), mix(noise(i + vec2(0.0, 1.0)), noise(i + vec2(1.0, 1.0)), f.x), f.y);
}
vec3 A(vec2 u) { return texture2D(uA, clamp(u, 0.0, 1.0)).rgb; }
vec3 B(vec2 u) { return texture2D(uB, clamp(u, 0.0, 1.0)).rgb; }
vec2 fold(vec2 u) { return 1.0 - abs(mod(u, 2.0) - 1.0); }
void main() {
  vec2 u = vUv;
  float e = p * p * (3.0 - 2.0 * p);
  vec3 c;
  if (uKind == 1) c = mix(A(u), vec3(0.0), min(1.0, p * 2.0)) * step(p, 0.5) + mix(vec3(0.0), B(u), max(0.0, p * 2.0 - 1.0)) * (1.0 - step(p, 0.5));
  else if (uKind == 2) c = p < 0.5 ? mix(A(u), vec3(1.0), p * 2.0) : mix(vec3(1.0), B(u), p * 2.0 - 1.0);
  else if (uKind == 3) c = u.x < 1.0 - e ? A(u + vec2(e, 0.0)) : B(u - vec2(1.0 - e, 0.0));
  else if (uKind == 4) c = u.x > e ? A(u - vec2(e, 0.0)) : B(u + vec2(1.0 - e, 0.0));
  else if (uKind == 5) c = u.y > e ? A(u - vec2(0.0, e)) : B(u + vec2(0.0, 1.0 - e));
  else if (uKind == 6) c = u.y < 1.0 - e ? A(u + vec2(0.0, e)) : B(u - vec2(0.0, 1.0 - e));
  else if (uKind == 7) c = mix(A(u), B(u), smoothstep(-0.04, 0.04, e * 1.08 - 0.04 - u.x));
  else if (uKind == 8) {
    vec2 d = u - 0.5;
    c = mix(A(0.5 + d / (1.0 + e * 1.6)), B(0.5 + d * (1.0 - (1.0 - e) * 0.35)), smoothstep(0.25, 0.75, p));
  } else if (uKind == 9) {
    vec2 d = (u - 0.5) * vec2(uAspect, 1.0);
    float r = e * length(vec2(uAspect, 1.0)) * 0.52;
    c = mix(B(u), A(u), smoothstep(r - 0.01, r + 0.01, length(d)));
  } else if (uKind == 10) {
    float s = sin(p * 3.14159265) * 0.06;
    vec3 x = vec3(0.0), y = vec3(0.0);
    for (int i = 0; i < 24; i++) {
      float n = float(i) + 0.5;
      vec2 o = vec2(cos(n * 2.399963), sin(n * 2.399963)) * sqrt(n / 24.0) * s * vec2(1.0 / uAspect, 1.0);
      x += A(u + o); y += B(u + o);
    }
    c = mix(x, y, e) / 24.0;
  } else if (uKind == 11) c = mix(A(u), B(u), smoothstep(-0.08, 0.08, p * 1.16 - 0.08 - (smooth2(u * vec2(uAspect, 1.0) * 9.0) * 0.7 + smooth2(u * vec2(uAspect, 1.0) * 31.0) * 0.3)));
  else if (uKind == 12) {
    float s = sin(p * 3.14159265), k = floor(p * 14.0);
    float j = (noise(vec2(floor(u.y * 18.0), k)) - 0.5) * s * 0.28 * step(0.45, noise(vec2(floor(u.y * 9.0), k + 3.0)));
    vec2 o = vec2(0.02 * s, 0.0), w = u + vec2(j, 0.0);
    c = p < 0.5 ? vec3(A(w + o).r, A(w).g, A(w - o).b) : vec3(B(w + o).r, B(w).g, B(w - o).b);
  } else if (uKind == 13) {
    float s = p < 0.5 ? 2.0 * p * p : 1.0 - 2.0 * (1.0 - p) * (1.0 - p), v = sin(p * 3.14159265) * 0.22;
    vec3 x = vec3(0.0);
    for (int i = 0; i < 12; i++) {
      float q = u.x + s * 3.0 + (float(i) / 11.0 - 0.5) * v;
      vec2 w = vec2(fold(vec2(q, 0.0)).x, u.y);
      x += q < 1.5 ? A(w) : B(vec2(1.0 - w.x, u.y));
    }
    c = x / 12.0;
  } else c = mix(A(u), B(u), e);
  gl_FragColor = vec4(c, 1.0);
}
