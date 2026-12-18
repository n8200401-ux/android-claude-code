// Спираль пара над стартовым кругом. Внутри цилиндра ничего не заслоняет камеру.
shader_type spatial;
render_mode unshaded, blend_mix, cull_back, depth_draw_never, shadows_disabled;
uniform float motion = 1.0;
void fragment() {
	float y = 1.0 - UV.y;
	float wave = TIME * motion * 0.6;
	float along = fract(y * 2.3 - wave - UV.x * 2.0);
	float strand = smoothstep(.02, .065, along) * (1.0 - smoothstep(.065, .16, along));
	float lines = pow(max(cos((UV.x * 10.0 + y * 0.8 - wave * .2) * 6.28318), 0.0), 12.0);
	float rings = smoothstep(.84, .98, fract(y * 2.5 - wave));
	float fade = smoothstep(0.0, .07, y) * (1.0 - smoothstep(.28, 1.0, y));
	ALBEDO = mix(vec3(.12, .78, .78), vec3(.86, 1.0, .92), strand + lines * .3);
	ALPHA = (.08 + .66 * strand + .24 * lines + rings * .25) * fade;
}
