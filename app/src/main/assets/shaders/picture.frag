// Colours one picture: adjustments, then a filter, then vignette and grain.
precision highp float;
uniform SAMPLER uSrc;      // filled in when the program is made: some drivers look for the video kind by name, even inside #ifdef
varying vec2 vUv;
varying vec2 vIn;
uniform float uAlpha;
uniform vec2 uPx;          // one source pixel
uniform float uAdj[11];    // brightness contrast saturation warmth tint highlights shadows sharpness vignette fade grain
uniform float uTime;
uniform mat3 uMix;         // filter: colour matrix ...
uniform vec3 uShade;       // ... tint of dark parts
uniform vec3 uLight;       // ... tint of light parts
uniform vec4 uTone;        // ... contrast, saturation, fade, vignette
uniform float uAmt;
uniform vec4 uKey;         // chroma key: colour, range (0 = off)
uniform float uAspect;
uniform float uHsl[24];    // eight colour bands: hue, saturation, lightness each
uniform float uHasHsl;
uniform sampler2D uCurve;  // 256 x 1: red, green, blue curves with the overall curve already applied
uniform float uHasCurve;
uniform vec2 uSize;        // size on the canvas in pixels, for corners and borders
uniform float uRound;      // corner radius, 0..0.5 of the shorter side
uniform vec4 uBorder;      // colour and width (part of the shorter side)
uniform float uShadowOnly; // 1 = only the silhouette, in black, for drop shadows

const vec3 L = vec3(0.2126, 0.7152, 0.0722);
float noise(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
vec3 contrast(vec3 c, float k) { return (c - 0.5) * (1.0 + k) + 0.5; }
vec2 chroma(vec3 c) { return vec2(dot(c, vec3(-0.169, -0.331, 0.5)), dot(c, vec3(0.5, -0.419, -0.081))); }

vec3 toHsl(vec3 c) {
  float hi = max(c.r, max(c.g, c.b)), lo = min(c.r, min(c.g, c.b)), d = hi - lo, l = (hi + lo) * 0.5;
  if (d < 0.0001) return vec3(0.0, 0.0, l);
  float s = d / max(0.0001, 1.0 - abs(2.0 * l - 1.0));
  float h = hi == c.r ? mod((c.g - c.b) / d, 6.0) : hi == c.g ? (c.b - c.r) / d + 2.0 : (c.r - c.g) / d + 4.0;
  return vec3(h / 6.0, min(s, 1.0), l);
}
vec3 toRgb(vec3 h) {
  vec3 k = clamp(abs(mod(h.x * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
  return h.z + h.y * (k - 0.5) * (1.0 - abs(2.0 * h.z - 1.0));
}
vec3 bands(vec3 c) {
  vec3 h = toHsl(c);
  float w = 0.0, dh = 0.0, ds = 0.0, dl = 0.0;
  for (int i = 0; i < 8; i++) {
    // red orange yellow green aqua blue purple pink
    float at = i == 0 ? 0.0 : i == 1 ? 0.083 : i == 2 ? 0.167 : i == 3 ? 0.333 : i == 4 ? 0.5 : i == 5 ? 0.628 : i == 6 ? 0.767 : 0.897;
    float wide = i == 0 || i == 1 || i == 2 ? 0.083 : i == 3 || i == 4 ? 0.16 : 0.135;
    float d = abs(h.x - at); d = min(d, 1.0 - d);
    float k = max(0.0, 1.0 - d / wide);
    k = k * k * (3.0 - 2.0 * k);
    w += k; dh += k * uHsl[i * 3]; ds += k * uHsl[i * 3 + 1]; dl += k * uHsl[i * 3 + 2];
  }
  float in1 = smoothstep(0.02, 0.18, h.y) / max(w, 0.35);
  h.x = fract(h.x + dh * in1 * 0.09);
  ds *= in1; dl *= in1;
  h.y = clamp(h.y * (1.0 + ds), 0.0, 1.0);
  h.z = clamp(h.z + dl * 0.28 * (1.0 - abs(2.0 * h.z - 1.0) * 0.6), 0.0, 1.0);
  return toRgb(h);
}
/** Distance to a rounded box, in pixels; negative inside. */
float edge(vec2 at, vec2 size, float r) {
  vec2 q = abs(at) - size * 0.5 + r;
  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

void main() {
  vec4 t = texture2D(uSrc, vUv);
#ifdef PREMUL
  if (t.a > 0.0) t.rgb /= t.a;
#endif
  vec3 c = t.rgb;
  float a = t.a * uAlpha;
  if (uKey.a > 0.0) {
    float d = distance(chroma(c), chroma(uKey.rgb));
    float r = uKey.a * 0.5;
    a *= smoothstep(r * 0.7, r * 1.15, d);
    float spill = 1.0 - smoothstep(r, r * 1.9, d);
    c = mix(c, vec3(dot(c, L)), spill * 0.7);
  }
  if (uAdj[7] > 0.0) {
    vec3 n = texture2D(uSrc, vUv + vec2(uPx.x, 0.0)).rgb + texture2D(uSrc, vUv - vec2(uPx.x, 0.0)).rgb
           + texture2D(uSrc, vUv + vec2(0.0, uPx.y)).rgb + texture2D(uSrc, vUv - vec2(0.0, uPx.y)).rgb;
    c += (c - n * 0.25) * uAdj[7] * 2.2;
  }
  c = max(c, 0.0) * exp2(uAdj[0] * 1.3);
  float l = dot(c, L);
  c += c * uAdj[6] * 1.3 * pow(1.0 - clamp(l, 0.0, 1.0), 3.0) + uAdj[6] * 0.05 * pow(1.0 - clamp(l, 0.0, 1.0), 4.0);
  c += uAdj[5] * 0.32 * smoothstep(0.35, 1.0, l) * (uAdj[5] > 0.0 ? vec3(1.0) : c);
  c = contrast(c, uAdj[1] * (uAdj[1] > 0.0 ? 0.8 : 0.6));
  c *= vec3(1.0 + uAdj[3] * 0.22, 1.0 + uAdj[3] * 0.03, 1.0 - uAdj[3] * 0.25);
  c *= vec3(1.0 + uAdj[4] * 0.12, 1.0 - uAdj[4] * 0.14, 1.0 + uAdj[4] * 0.12);
  c = mix(vec3(dot(c, L)), c, 1.0 + uAdj[2] * (uAdj[2] > 0.0 ? 1.1 : 1.0));
  c = mix(c, c * 0.72 + 0.17, uAdj[9]);
  c = clamp(c, 0.0, 1.0);
  if (uHasCurve > 0.5) c = vec3(texture2D(uCurve, vec2(c.r * 0.99609 + 0.00195, 0.5)).r, texture2D(uCurve, vec2(c.g * 0.99609 + 0.00195, 0.5)).g, texture2D(uCurve, vec2(c.b * 0.99609 + 0.00195, 0.5)).b);
  if (uHasHsl > 0.5) c = bands(c);

  vec3 f = uMix * c;
  float m = clamp(dot(f, L), 0.0, 1.0);
  f += uShade * (1.0 - m) * (1.0 - m) + uLight * m * m;
  f = contrast(f, uTone.x);
  f = mix(vec3(dot(f, L)), f, 1.0 + uTone.y);
  f = mix(f, f * 0.74 + 0.15, uTone.z);
  c = mix(c, clamp(f, 0.0, 1.0), uAmt);

  vec2 q = (vIn - 0.5) * vec2(max(uAspect, 1.0), max(1.0 / uAspect, 1.0));
  float v = smoothstep(0.32, 1.0, length(q));
  c *= 1.0 - v * clamp(uAdj[8] + uTone.w * uAmt, 0.0, 1.0) * 0.92;
  if (uAdj[10] > 0.0) c += (noise(floor(vUv / uPx * 0.5) + fract(uTime) * 91.7) - 0.5) * uAdj[10] * 0.34;
  c = clamp(c, 0.0, 1.0);
  if (uRound > 0.0 || uBorder.a > 0.0) {
    float m = min(uSize.x, uSize.y);
    float d = edge((vIn - 0.5) * uSize, uSize, uRound * m);
    float inside = clamp(0.5 - d, 0.0, 1.0);
    if (uBorder.a > 0.0) {
      float k = clamp(d + uBorder.a * m + 0.5, 0.0, 1.0);
      a = mix(a, uAlpha, k);
      c = mix(c, uBorder.rgb, k);
    }
    a *= uRound > 0.0 ? inside : 1.0;
  }
  if (uShadowOnly > 0.5) c = vec3(0.0);
  gl_FragColor = vec4(c * a, a);
}
