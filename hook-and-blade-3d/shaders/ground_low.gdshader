// На слабых GPU достаточно карты местности и одного слоя фактуры.
shader_type spatial;
render_mode cull_back, specular_disabled, vertex_lighting;
uniform sampler2D cmap : filter_linear, repeat_disable;
uniform sampler2DArray surf : filter_linear_mipmap, repeat_enable;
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
		float layer = clamp(15.0 - floor((kind - 140.0) / 25.0), 11.0, 15.0);
		vec3 grain = texture(surf, vec3(terrain_pos * 0.23, layer)).rgb;
		float mean = layer < 11.5 ? 0.43 : (layer < 12.5 ? 0.6 : 0.51);
		color *= clamp(1.0 + (dot(grain, vec3(0.3, 0.59, 0.11)) - mean) * 0.68, 0.8, 1.2);
	}
	ALBEDO = color;
}
