// Без 16-слойного атласа. Небольшая вариация оттенков на земле
// привязана к миру и затухает вдали, чтобы не рябить на ходу.
shader_type spatial;
render_mode fog_disabled, cull_back, specular_disabled, vertex_lighting;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform vec2 world_size;
uniform vec3 horizon : source_color = vec3(.7, .82, .88);
uniform float view_range = 190.0;
varying vec2 terrain_pos;

void vertex() {
	terrain_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xz;
}

void fragment() {
	float dist = distance(terrain_pos, CAMERA_POSITION_WORLD.xz);
	vec2 uv = 1.0 - abs(1.0 - abs(terrain_pos / world_size));
	vec4 ground = texture(cmap, uv);
	vec3 color = ground.rgb;
	float kind = ground.a * 255.0;
	if (kind > 139.0) {
		vec2 p = fract(floor(terrain_pos * 5.0) * vec2(0.1031, 0.11369));
		p += dot(p, p.yx + 19.19);
		float grain = fract((p.x + p.y) * p.x) - 0.5;
		float near_k = 1.0 - smoothstep(8.0, 32.0, distance(terrain_pos, CAMERA_POSITION_WORLD.xz));
		color *= 1.0 + grain * near_k * 0.075;
	}
	// За последним рядом построек земля сливается с дымкой у подножия гор.
	float outside = length(max(abs(terrain_pos - world_size * .5) - world_size * .5, vec2(0.0)));
	float haze = max(smoothstep(.24, 1.15, dist / view_range), smoothstep(0.0, 74.0, outside));
	ALBEDO = color * (1.0 - haze);
	EMISSION = horizon * vec3(.85,.92,.96) * haze;
}
