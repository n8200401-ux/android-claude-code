// Аниме-свет: солнце в два тона с мягкой границей, тени, подсветка по краю.
// Альфа цвета вершины — вид поверхности, по ней рисуется узор:
// 0.9 кладка, 0.8 черепица, 0.7 доски, 0.6 листва, 0.5 штукатурка, 0.4 солома, 0.3 камень, 0.2 металл, 0.1 кора.
shader_type spatial;
render_mode cull_back, specular_disabled;
#include "res://shaders/common.gdshaderinc"

global uniform float night_k;
uniform vec4 tint : source_color = vec4(1.0);
uniform vec4 glow : source_color = vec4(0.0, 0.0, 0.0, 1.0);
uniform float glow_day = 0.0;
uniform float rim = 0.18;

varying vec3 wp;
varying vec3 wn;

void vertex() {
	wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	wn = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

vec3 surface(vec3 c, float id, vec3 p, vec3 n) {
	float k = floor(id * 10.0 + 0.5);
	if (k > 9.5) return c;
	if (k < 0.5) {
		// кожа Колосса: пятна и тонкие жилы
		float fib = smoothstep(0.55, 1.0, sin(p.y * 7.0 + vnoise(p * 1.7) * 5.0));
		return c * (0.9 + 0.14 * vnoise(p * 1.2)) * (1.0 - 0.07 * fib);
	}
	float along = abs(n.x) > abs(n.z) ? p.z : p.x;
	vec2 uv = abs(n.y) > 0.75 ? p.xz : vec2(along, p.y);
	if (k == 9.0) {
		float row = floor(uv.y / 0.5);
		float u = uv.x / 0.95 + row * 0.5;
		vec2 f = vec2(fract(u), fract(uv.y / 0.5));
		float mortar = clamp(step(f.x, 0.05) + step(f.y, 0.08), 0.0, 1.0);
		float h = hash2(vec2(floor(u), row));
		return c * mix(0.86 + h * 0.22, 0.66, mortar) * (0.93 + 0.12 * vnoise(p * 3.0));
	} else if (k == 8.0) {
		float row = p.y / 0.28;
		float u = along / 0.4 + floor(row) * 0.5;
		float fy = fract(row), fx = fract(u);
		float sc = smoothstep(0.0, 0.3, fy) * (1.0 - 0.45 * pow(abs(fx - 0.5) * 2.0, 4.0));
		float h = hash2(vec2(floor(u), floor(row)));
		return c * (0.7 + 0.34 * sc) * (0.9 + h * 0.16);
	} else if (k == 7.0) {
		float u = uv.x / 0.3;
		float gap = step(fract(u), 0.06);
		float h = hash2(vec2(floor(u), 3.0));
		float grain = vnoise(vec3(u * 3.0, uv.y * 0.7, 0.0));
		return c * (0.84 + h * 0.18) * (0.9 + grain * 0.15) * (1.0 - gap * 0.35);
	} else if (k == 6.0) {
		float n1 = vnoise(p * 1.6);
		float n2 = vnoise(p * 5.0);
		vec3 cc = c * (0.74 + 0.42 * n1) + vec3(0.05, 0.06, 0.0) * step(0.72, n2);
		return mix(cc, cc * vec3(1.08, 1.05, 0.85), smoothstep(0.55, 0.85, vnoise(p * 0.6)));
	} else if (k == 5.0) {
		return c * (0.94 + 0.09 * vnoise(p * 2.5)) * (1.0 - 0.06 * step(0.8, vnoise(p * 9.0)));
	} else if (k == 4.0) {
		return c * (0.8 + 0.28 * vnoise(vec3(along * 10.0, p.y * 1.2, 0.0)));
	} else if (k == 3.0) {
		float n1 = vnoise(p * 1.3);
		float cr = smoothstep(0.47, 0.5, vnoise(p * 3.5)) - smoothstep(0.5, 0.53, vnoise(p * 3.5));
		return c * (0.78 + 0.36 * n1) * (1.0 - cr * 0.3);
	} else if (k == 1.0) {
		return c * (0.72 + 0.38 * vnoise(vec3(p.x * 7.0, p.y * 0.9, p.z * 7.0)));
	}
	return c;
}

void fragment() {
	vec3 base = COLOR.rgb * tint.rgb;
	float dist = length(wp - CAMERA_POSITION_WORLD);
	float detail = 1.0 - smoothstep(35.0, 80.0, dist);
	vec3 c = mix(base, surface(base, COLOR.a, wp, normalize(wn)), detail);
	ALBEDO = c;
	float fres = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), 3.0);
	EMISSION = glow.rgb * mix(glow_day, 1.0, night_k) + c * fres * rim * (1.0 - night_k * 0.6);
}

void light() {
	float d = dot(NORMAL, LIGHT);
	float t = smoothstep(-0.03, 0.1, d) * (0.82 + 0.18 * clamp(d, 0.0, 1.0));
	DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * t / PI;
}
