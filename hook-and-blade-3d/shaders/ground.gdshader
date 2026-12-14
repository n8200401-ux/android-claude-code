// Земля: карта цвета (2 пикселя на метр), в альфе — вид покрытия.
// Трава с переливами, брусчатка из отдельных камней, колеи на дорогах, грядки, песок, вода с бликами.
shader_type spatial;
render_mode cull_back, specular_disabled;
#include "res://shaders/common.gdshaderinc"
global uniform float night_k;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform sampler2D kmap : filter_nearest, repeat_disable;
uniform vec2 world_size;
varying vec3 wp;

void vertex() { wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz; }

// брусчатка: ячейки Вороного
vec2 cobble(vec2 p) {
	vec2 i = floor(p), f = fract(p);
	float d1 = 8.0, d2 = 8.0; float id = 0.0;
	for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
		vec2 g = vec2(float(x), float(y));
		vec2 o = vec2(hash2(i + g), hash2(i + g + 17.0)) * 0.7 + 0.15;
		float d = length(g + o - f);
		if (d < d1) { d2 = d1; d1 = d; id = hash2(i + g + 3.1); } else if (d < d2) { d2 = d; }
	}
	return vec2(d2 - d1, id);
}

void fragment() {
	vec2 uv = wp.xz / world_size;
	vec3 c = texture(cmap, uv).rgb;
	float kind = texture(kmap, uv).a * 255.0;
	float dist = length(wp - CAMERA_POSITION_WORLD);
	float detail = 1.0 - smoothstep(30.0, 90.0, dist);
	float big = vnoise2(wp.xz * 0.08);
	float n = vnoise2(wp.xz * 0.9) * 0.6 + vnoise2(wp.xz * 3.7) * 0.4;
	vec3 d = c;
	if (kind < 140.0) {
		float w = sin(wp.x * 0.9 + TIME * 1.4) * sin(wp.z * 1.1 - TIME * 1.1);
		float w2 = sin(wp.x * 2.3 - TIME * 2.0 + wp.z * 1.7);
		d = mix(c, vec3(0.86, 0.97, 0.96), smoothstep(0.8, 0.95, w) * 0.55 + smoothstep(0.92, 0.99, w2) * 0.3);
	} else if (kind > 240.0) {
		d = c * (0.86 + 0.2 * n) * (0.92 + 0.14 * big);
		d = mix(d, d * vec3(1.1, 1.08, 0.82), smoothstep(0.6, 0.9, vnoise2(wp.xz * 0.25)) * 0.6);
		d += vec3(0.04, 0.05, 0.0) * step(0.8, vnoise2(wp.xz * 9.0)) * detail;
	} else if (kind > 215.0) {
		vec2 cb = cobble(wp.xz * 2.4);
		float edge = smoothstep(0.02, 0.12, cb.x);
		d = c * (0.84 + cb.y * 0.22) * mix(0.62, 1.0, mix(1.0, edge, detail)) * (0.95 + 0.08 * n);
	} else if (kind > 190.0) {
		d = c * (0.88 + 0.18 * n) * (1.0 - 0.07 * step(0.75, vnoise2(wp.xz * 6.0)));
	} else if (kind > 165.0) {
		float row = sin(wp.z * 6.2832 / 1.4);
		d = c * (0.86 + 0.16 * smoothstep(-0.2, 0.6, row) * detail + 0.08 * n);
	} else {
		d = c * (0.9 + 0.14 * n);
	}
	ALBEDO = d;
}

void light() {
	DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * 0.95 / PI;
}
