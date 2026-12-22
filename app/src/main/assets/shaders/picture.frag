// Colours one picture: adjustments, then a filter, then vignette and grain.
precision highp float;
#ifdef OES
uniform samplerExternalOES uSrc;
#else
uniform sampler2D uSrc;
#endif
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

const vec3 L = vec3(0.2126, 0.7152, 0.0722);
float noise(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
vec3 contrast(vec3 c, float k) { return (c - 0.5) * (1.0 + k) + 0.5; }
vec2 chroma(vec3 c) { return vec2(dot(c, vec3(-0.169, -0.331, 0.5)), dot(c, vec3(0.5, -0.419, -0.081))); }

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
  gl_FragColor = vec4(clamp(c, 0.0, 1.0) * a, a);
}
