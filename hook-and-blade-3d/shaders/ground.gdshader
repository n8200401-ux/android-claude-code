// Земля: карта цвета (2 пикселя на метр), в альфе — вид покрытия.
// Трава, брусчатка, дороги, грядки и песок — из текстур (textures/surfaces.jpg), вода с бликами.
shader_type spatial;
render_mode fog_disabled, cull_back, specular_disabled;
#include "res://shaders/common.gdshaderinc"
#include "res://shaders/surfaces.gdshaderinc"
uniform sampler2DArray surf : filter_linear_mipmap, repeat_enable;
global uniform float night_k;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform sampler2D kmap : filter_nearest, repeat_disable;
uniform vec2 world_size;
uniform vec3 horizon : source_color = vec3(.7, .82, .88);
uniform float view_range = 190.0;
uniform float detail_range = 95.0;
varying vec3 wp;

void vertex() { wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz; }

vec3 tex(int layer, vec2 p) {
	return texture(surf, vec3(p * SURF_SCALE[layer], float(layer))).rgb;
}

vec3 terrain(vec2 uv, vec3 c, float dist) {
	// края покрытий рваные, а не по пикселям карты
	vec2 jit = vec2(vnoise2(wp.xz * 1.1), vnoise2(wp.xz * 1.1 + 31.7)) - 0.5;
	vec2 uk = uv + jit * 0.9 / world_size;
	// берег: доля воды по 4 соседним клеткам карты (билинейно) — контур плавный, без «лесенки»
	vec2 ts = vec2(textureSize(kmap, 0));
	vec2 pt = uk * ts - 0.5;
	ivec2 i0 = ivec2(floor(pt));
	vec2 f = fract(pt);
	ivec2 im = ivec2(ts) - 1;
	float k00 = texelFetch(kmap, clamp(i0, ivec2(0), im), 0).a * 255.0;
	float k10 = texelFetch(kmap, clamp(i0 + ivec2(1, 0), ivec2(0), im), 0).a * 255.0;
	float k01 = texelFetch(kmap, clamp(i0 + ivec2(0, 1), ivec2(0), im), 0).a * 255.0;
	float k11 = texelFetch(kmap, clamp(i0 + ivec2(1, 1), ivec2(0), im), 0).a * 255.0;
	float wv = mix(mix(step(k00, 139.0), step(k10, 139.0), f.x), mix(step(k01, 139.0), step(k11, 139.0), f.x), f.y);
	float kind = max(max(k00, k10), max(k01, k11));
	if (wv < 0.5) {
		// суша: ближайшая клетка, а если она — вода, то любая соседняя суша
		float kn = texture(kmap, uk).a * 255.0;
		if (kn >= 140.0) kind = kn;
	} else {
		kind = 0.0;
	}
	vec3 d = c;
	if (kind < 140.0) {
		// блики — пятнами шума, а не правильной сеткой полос
		vec2 q = wp.xz * 0.35 + vec2(TIME * 0.05, -TIME * 0.04);
		float n1 = vnoise2(q * 2.0 + vec2(vnoise2(q * 0.7 + TIME * 0.03)) * 1.5);
		float n2 = vnoise2(wp.xz * 1.3 - vec2(TIME * 0.12, TIME * 0.09));
		float gl = smoothstep(0.74, 0.86, n1) * 0.5 + smoothstep(0.82, 0.9, n2 * n1 * 1.4) * 0.35;
		// глубина — мягким переходом, а не ступенями клеток карты (усредняем только водные клетки)
		vec3 acc = vec3(0.0);
		float wn = 0.0;
		for (int i = 0; i < 4; i++) {
			float an = float(i) * 1.570796 + 0.3;
			float rr = (i % 2 == 0) ? 1.8 : 3.6;
			vec2 su = uv + vec2(cos(an), sin(an)) * rr / ts;
			float sw = step(texture(kmap, su).a * 255.0, 139.0);
			acc += texture(cmap, su).rgb * sw;
			wn += sw;
		}
		vec3 wc = wn > 0.5 ? acc / wn : vec3(0.36, 0.64, 0.68);
		d = mix(wc, vec3(0.86, 0.97, 0.96), gl * (1.0 - smoothstep(60.0, 160.0, dist)));
		// узкая светлая кромка у берега
		d = mix(d, vec3(0.78, 0.9, 0.86), (1.0 - smoothstep(0.5, 0.62, wv)) * 0.5);
	} else {
		int layer = 15;
		if (kind > 165.0) layer = 14;
		if (kind > 190.0) layer = 13;
		if (kind > 215.0) layer = 12;
		if (kind > 240.0) layer = 11;
		vec3 t = tex(layer, wp.xz);
		if (dist < 50.0 && (layer == 11 || layer == 13)) t = mix(t, tex(layer, wp.xz * 0.31 + 0.37), 0.4 * (1.0 - smoothstep(30.0, 50.0, dist)));
		vec3 rec = c * clamp(dot(t, vec3(0.3, 0.59, 0.11)) / max(dot(SURF_REF[layer], vec3(0.3, 0.59, 0.11)), 0.04), 0.0, 2.5);
		d = mix(t, rec, SURF_TINT[layer]);
	}
	return d;
}

void fragment() {
	vec2 uv = 1.0 - abs(1.0 - abs(wp.xz / world_size));
	vec3 base = texture(cmap, uv).rgb;
	float dist = length(wp - CAMERA_POSITION_WORLD);
	vec3 color = base;
	if (dist < detail_range) {
		color = mix(terrain(uv, base, dist), base, smoothstep(detail_range * 0.72, detail_range, dist));
	}
	// За последним рядом построек земля сливается с дымкой у подножия гор.
	float outside = length(max(abs(wp.xz - world_size * .5) - world_size * .5, vec2(0.0)));
	float haze = max(smoothstep(.24, 1.15, dist / view_range), smoothstep(0.0, 74.0, outside));
	ALBEDO = color * (1.0 - haze);
	EMISSION = horizon * vec3(.85,.92,.96) * haze;
}

void light() {
	DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * 0.95 / PI;
}
