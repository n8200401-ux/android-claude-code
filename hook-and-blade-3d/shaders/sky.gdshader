// Небо: градиент, солнце или луна, облака
shader_type sky;
#include "res://shaders/horizon.gdshaderinc"
uniform vec3 top_col : source_color = vec3(0.42, 0.62, 0.86);
uniform vec3 hor_col : source_color = vec3(0.8, 0.86, 0.9);
uniform vec3 sun_col : source_color = vec3(1.0, 0.95, 0.8);
uniform vec3 sun_dir = vec3(0.4, 0.7, 0.3);
uniform float clouds = 1.0;
uniform float night = 0.0;
float h2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float n2(vec2 p) { vec2 i = floor(p), f = fract(p); vec2 u = f * f * (3.0 - 2.0 * f);
	return mix(mix(h2(i), h2(i + vec2(1, 0)), u.x), mix(h2(i + vec2(0, 1)), h2(i + vec2(1, 1)), u.x), u.y); }
void sky() {
	vec3 d = EYEDIR;
	float h = clamp(d.y, 0.0, 1.0);
	vec3 c = mix(hor_col, top_col, pow(h, 0.55));
	if (d.y < 0.0) c = hor_col * 0.92;
	vec3 sd = normalize(sun_dir);
	float s = dot(d, sd);
	c += sun_col * (smoothstep(0.9993, 0.9997, s) * 1.6 + pow(max(s, 0.0), 24.0) * 0.18);
	if (d.y > 0.02) {
		vec2 p = d.xz / (d.y + 0.15) * 1.6 + vec2(TIME * 0.006, 0.0);
		float cl = n2(p) * 0.55 + n2(p * 2.3) * 0.3 + n2(p * 5.1) * 0.15;
		cl = smoothstep(0.52, 0.78, cl) * clouds * smoothstep(0.02, 0.2, d.y);
		vec3 ccol = mix(vec3(1.0, 0.98, 0.96), vec3(0.3, 0.32, 0.45), night);
		c = mix(c, ccol, cl * 0.85);
		// звёзды
		float st = step(0.9965, h2(floor(d.xz / (d.y + 0.3) * 220.0)));
		c += vec3(st) * night * (1.0 - cl) * 0.9;
	}
	COLOR = ranges(c, d, hor_col, night);
}
