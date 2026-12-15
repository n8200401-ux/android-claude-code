// Мягкая светотень и узкий контровой свет на силуэте.
shader_type spatial;
render_mode cull_back, specular_disabled;
global uniform float night_k;

// Для головы альфа вершины хранит номер подвижной части лица.
// У остальных сеток альфа равна 1. Координаты в миллиметрах от линии глаз.
uniform vec4 expression = vec4(0.0); // веки, взгляд по X, брови, раскрытие рта
uniform vec3 proportions = vec3(31.0, 24.0, 0.4);

void vertex() {
	int part = int(COLOR.a * 10.0 + 0.5);
	if (part < 10) {
		vec3 p = (VERTEX - vec3(0.0, 0.115, -0.009)) * 1000.0;
		float blink = expression.x;
		float t = (abs(p.x) - proportions.x) / 15.0;
		float seam = 1.85 * t - 1.0 + t * t;
		if (part == 1 || part == 2) {
			// Белок и радужка уходят за сомкнутые веки.
			if (part == 1) {
				float dx = expression.y * 3.1;
				p.x += dx;
				p.z += dx * sign(p.x) * (0.30 + 0.5 * t);
			}
			p.y = mix(p.y, seam, blink);
			p.z += blink * 3.0;
		} else if (part == 3 || part == 4) {
			// Складка у глазницы остаётся на месте, двигается кромка века.
			float edge = 1.0 - smoothstep(7.0, 10.0, abs(p.y - t * 1.85));
			p.y = mix(p.y, seam + (part == 3 ? -0.32 : 0.32), blink * edge);
			p.z -= 2.0 * blink * edge;
		} else if (part == 8) {
			// Край сомкнутого века сохраняет толщину.
			p.y = mix(p.y, seam + (p.y - t * 1.85 - 5.0) * 0.38, blink);
			p.z -= blink * 3.4;
		} else if (part == 5) {
			p.y += 2.5 * expression.z - blink * 0.7;
		} else if (part == 6 || part == 7) {
			float x = p.x / proportions.y;
			float line = -60.0 + proportions.z*x*x - 0.44*cos(x*6.283185);
			float open = expression.w * max(0.0, 1.0 - x*x);
			if (part == 6 || p.y < line) {
				p.y -= open * 5.8;
				p.z -= open * 0.4;
			}
		}
		VERTEX = p * 0.001 + vec3(0.0, 0.115, -0.009);
	}
}

void fragment() {
	ALBEDO = COLOR.rgb;
	float edge = 1.0 - max(0.0, dot(NORMAL, VIEW));
	EMISSION = vec3(0.12, 0.15, 0.17) * edge * edge * edge * (1.0 - 0.7 * night_k);
}

void light() {
	float cosine = dot(NORMAL, LIGHT);
	float diffuse = max(0.0, (cosine + 0.32) / 1.32);
	vec3 light = LIGHT_COLOR * ATTENUATION / PI;
	DIFFUSE_LIGHT += light * diffuse;
	float sheen = pow(max(0.0, dot(NORMAL, normalize(VIEW + LIGHT))), 22.0);
	SPECULAR_LIGHT += light * (0.046 * sheen * diffuse);
}
