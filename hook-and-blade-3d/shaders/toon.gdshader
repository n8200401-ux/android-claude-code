// Аниме-свет: солнце в два тона с мягкой границей, тени, подсветка по краю.
// Альфа цвета вершины — вид поверхности (×20: 18 кладка, 16 черепица, 14 доски, 12 листва, 10 штукатурка,
// 8 солома, 6 камень, 4 металл, 3 ткань, 2 кора, 0 кожа Колосса, 20 — без текстуры).
shader_type spatial;
render_mode cull_back, specular_disabled;
#include "res://shaders/common.gdshaderinc"
#include "res://shaders/surfaces.gdshaderinc"
uniform sampler2DArray surf : filter_linear_mipmap, repeat_enable;

global uniform float night_k;
uniform vec4 tint : source_color = vec4(1.0);
uniform vec4 glow : source_color = vec4(0.0, 0.0, 0.0, 1.0);
uniform float glow_day = 0.0;
uniform float rim = 0.13;
uniform float soft = 0.0;   // 1 — мягкий переход света в тень (лица людей)

varying vec3 wp;
varying vec3 wn;

void vertex() {
	wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	wn = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

// текстура поверхности по её виду (альфа цвета вершины), наложение по координатам мира;
// текстура перекрашивается в цвет вершины, чтобы дома, крыши и листва оставались разноцветными
// вдали (за 75–140 м) текстура плавно сменяется её средним цветом — без «провала» в чистый цвет вершины
vec3 surface(vec3 c, float id, vec3 p, vec3 n, float dist) {
	int k = int(floor(id * 20.0 + 0.5));
	if (k >= 20) return c;
	int layer = k / 2;
	if (k == 3) layer = 10;
	vec2 uv;
	bool roof = (layer == 8) || (layer == 4);
	if (abs(n.y) > 0.7 && !roof) uv = p.xz;
	else if (abs(n.x) > abs(n.z)) uv = vec2(p.z * sign(n.x), -p.y);
	else uv = vec2(-p.x * sign(n.z), -p.y);
	vec3 far = mix(SURF_REF[layer], c, SURF_TINT[layer]);
	if (dist >= 140.0) return far;
	vec3 t = texture(surf, vec3(uv * SURF_SCALE[layer], float(layer))).rgb;
	vec3 rec = c * clamp(dot(t, vec3(0.3, 0.59, 0.11)) / max(dot(SURF_REF[layer], vec3(0.3, 0.59, 0.11)), 0.04), 0.0, 2.5);
	vec3 near = mix(t, rec, SURF_TINT[layer]);
	// Вместо белых бликов на листве оставляем цвет кроны.
	if (layer == 6) near = mix(c, near, .54);
	return mix(near, far, smoothstep(75.0, 140.0, dist));
}

void fragment() {
	vec3 base = COLOR.rgb * tint.rgb;
	float dist = length(wp - CAMERA_POSITION_WORLD);
	vec3 c = surface(base, COLOR.a, wp, normalize(wn), dist);
	ALBEDO = c;
	float fres = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), 3.0);
	EMISSION = glow.rgb * mix(glow_day, 1.0, night_k) + c * fres * rim * (1.0 - night_k * 0.6);
}

void light() {
	float d = dot(NORMAL, LIGHT);
	float t = smoothstep(-0.03, 0.1, d) * (0.82 + 0.18 * clamp(d, 0.0, 1.0));
	float ts = smoothstep(-0.55, 0.75, d) * (0.85 + 0.15 * clamp(d, 0.0, 1.0));
	t = mix(t, ts, soft);
	DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * t / PI;
}
