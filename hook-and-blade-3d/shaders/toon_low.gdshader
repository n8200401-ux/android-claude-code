// Цвета запечены в сетку. У фонарей и окон сохраняется ночное свечение.
shader_type spatial;
render_mode cull_back, specular_disabled, vertex_lighting;
global uniform float night_k;
uniform vec4 tint : source_color = vec4(1.0);
uniform vec4 glow : source_color = vec4(0.0);
uniform float glow_day = 0.0;

void fragment() {
	ALBEDO = COLOR.rgb * tint.rgb;
	EMISSION = glow.rgb * mix(glow_day, 1.0, night_k);
}
