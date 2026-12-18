// Рельеф по направлению взгляда, без шва при полном обороте камеры.
float ridge_hash(float i) {
	return fract(sin(i * 41.37) * 7254.53);
}

float crag(float angle, float count, float seed) {
	float v = angle * count;
	float u = fract(v);
	return mix(ridge_hash(mod(floor(v), count) + seed),
		ridge_hash(mod(floor(v)+1.0, count) + seed), u);
}

vec3 ranges(vec3 sky, vec3 dir, vec3 haze, float dark) {
	if (dir.y > 0.26) return sky;
	float a = atan(dir.z, dir.x) / 6.2831853 + 0.5;
	float rock = crag(a, 48.0, 211.0);
	float grain = crag(a, 193.0, 36.0);
	float peak = 0.036 + crag(a, 21.0, 8.0)*0.132 + rock*.058 + grain*.019;
	float front = 0.008 + crag(a, 37.0, 92.0)*0.083 + grain*.013;
	vec3 ridge = haze * vec3(.62, .72, .85);
	float snow = smoothstep(.131, .19, dir.y + .028*grain - .023*rock);
	float facet = smoothstep(.0, .09, crag(a+.001, 48.0, 211.0) - rock);
	ridge *= .97 + .075 * facet;
	ridge = mix(ridge, haze*1.05, snow*.75*(1.0-dark*.7));
	vec3 c = mix(sky, ridge, 1.0 - smoothstep(peak-.0015, peak+.0015, dir.y));
	vec3 foothills = haze * vec3(.46,.61,.74);
	c = mix(c, foothills, 1.0 - smoothstep(front-.002,front+.002,dir.y));
	return mix(haze * vec3(.85,.92,.96), c, smoothstep(-.036,.079,dir.y));
}
