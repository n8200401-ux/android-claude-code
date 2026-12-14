// Земля: карта цвета (2 пикселя на метр), в альфе — вид покрытия.
// Трава, брусчатка, дороги, грядки и песок — из текстур (textures/surfaces.jpg), вода с бликами.
shader_type spatial;
render_mode cull_back, specular_disabled;
#include "res://shaders/common.gdshaderinc"
#include "res://shaders/surfaces.gdshaderinc"
uniform sampler2DArray surf : filter_linear_mipmap, repeat_enable;
global uniform float night_k;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform sampler2D kmap : filter_nearest, repeat_disable;
uniform vec2 world_size;
varying vec3 wp;

void vertex() { wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz; }

vec3 tex(int layer, vec2 p) {
	return texture(surf, vec3(p * SURF_SCALE[layer], float(layer))).rgb;
}

void fragment() {
	// края покрытий рваные, а не по пикселям карты
	vec2 jit = vec2(vnoise2(wp.xz * 1.1), vnoise2(wp.xz * 1.1 + 31.7)) - 0.5;
	vec2 uv = wp.xz / world_size;
	vec2 uk = (wp.xz + jit * 0.9) / world_size;
	vec3 c = texture(cmap, uv).rgb;
	float kind = texture(kmap, uk).a * 255.0;
	float dist = length(wp - CAMERA_POSITION_WORLD);
	float detail = 1.0 - smoothstep(120.0, 240.0, dist);
	vec3 d = c;
	if (kind < 140.0) {
		float w = sin(wp.x * 0.9 + TIME * 1.4) * sin(wp.z * 1.1 - TIME * 1.1);
		float w2 = sin(wp.x * 2.3 - TIME * 2.0 + wp.z * 1.7);
		d = mix(c, vec3(0.86, 0.97, 0.96), smoothstep(0.8, 0.95, w) * 0.55 + smoothstep(0.92, 0.99, w2) * 0.3);
	} else {
		int layer = 15;
		if (kind > 165.0) layer = 14;
		if (kind > 190.0) layer = 13;
		if (kind > 215.0) layer = 12;
		if (kind > 240.0) layer = 11;
		vec3 t = tex(layer, wp.xz);
		if (layer == 11 || layer == 13) t = mix(t, tex(layer, wp.xz * 0.31 + 0.37), 0.4);
		vec3 rec = c * clamp(dot(t, vec3(0.3, 0.59, 0.11)) / max(dot(SURF_REF[layer], vec3(0.3, 0.59, 0.11)), 0.04), 0.0, 2.5);
		d = mix(c, mix(t, rec, SURF_TINT[layer]), detail);
	}
	ALBEDO = d;
}

void light() {
	DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * 0.95 / PI;
}
