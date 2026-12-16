// Воротник неподвижен. Пружина задаёт изгиб, который растёт к подолу.
shader_type spatial;
render_mode cull_back, vertex_lighting, specular_disabled;
uniform vec2 motion;

void vertex() {
	float drop = max(0.41 - VERTEX.y, 0.0);
	float t = min(drop * 1.25, 1.0);
	float angle = motion.x * (0.35 + 0.36 * t + 0.07 * t * sin(motion.y - t * 4.0));
	float s = sin(angle);
	float c = cos(angle);
	VERTEX.y += drop * (1.0 - c);
	VERTEX.z += drop * s;
	NORMAL.yz = mat2(vec2(c, -s), vec2(s, c)) * NORMAL.yz;
}

void fragment() {
	ALBEDO = COLOR.rgb;
}
