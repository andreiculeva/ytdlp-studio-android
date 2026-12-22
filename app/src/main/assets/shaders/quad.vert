// A unit square placed anywhere. uPos maps it onto the canvas, uUv onto the picture.
attribute vec2 aPos;
uniform mat3 uPos;
uniform mat3 uUv;
uniform mat4 uTex;
varying vec2 vUv;
varying vec2 vIn;
void main() {
  vec2 b = (uUv * vec3(aPos, 1.0)).xy;
  vUv = (uTex * vec4(b.x, 1.0 - b.y, 0.0, 1.0)).xy;
  vIn = aPos;
  gl_Position = vec4((uPos * vec3(aPos, 1.0)).xy, 0.0, 1.0);
}
