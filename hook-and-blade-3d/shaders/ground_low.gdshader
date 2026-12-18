// Без 16-слойного атласа. Небольшая вариация оттенков на земле
// привязана к миру и затухает вдали, чтобы не рябить на ходу.
shader_type spatial;
render_mode cull_back, specular_disabled, vertex_lighting;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform vec2 world_size;
varying vec2 terrain_pos;

void vertex() {
	terrain_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xz;
}

void fragment() {
	vec4 ground = texture(cmap, terrain_pos / world_size);
	vec3 color = ground.rgb;
	float kind = ground.a * 255.0;
	if (kind > 139.0) {
		vec2 p = fract(floor(terrain_pos * 5.0) * vec2(0.1031, 0.11369));
		p += dot(p, p.yx + 19.19);
		float grain = fract((p.x + p.y) * p.x) - 0.5;
		float near_k = 1.0 - smoothstep(8.0, 32.0, distance(terrain_pos, CAMERA_POSITION_WORLD.xz));
		color *= 1.0 + grain * near_k * 0.075;
	}
	ALBEDO = color;
}
