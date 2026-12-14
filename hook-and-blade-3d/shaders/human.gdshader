// Мягкая светотень и узкий контровой свет на силуэте.
shader_type spatial;
render_mode cull_back, specular_disabled;
global uniform float night_k;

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
