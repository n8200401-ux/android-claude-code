shader_type sky;
#include "res://shaders/horizon.gdshaderinc"
uniform vec3 top_col : source_color;
uniform vec3 hor_col : source_color;
uniform vec3 sun_dir;
uniform float night;

void sky() {
	float h = sqrt(clamp(EYEDIR.y, 0.0, 1.0));
	float disc = smoothstep(0.9990, 0.9996, dot(EYEDIR, sun_dir));
	COLOR = mix(hor_col, top_col, h) + mix(vec3(1.0, 0.94, 0.73), vec3(0.7, 0.81, 1.0), night) * disc;
	COLOR = ranges(COLOR, EYEDIR, hor_col, night);
}
