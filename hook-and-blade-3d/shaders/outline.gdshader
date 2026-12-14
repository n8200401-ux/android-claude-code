// Контур в аниме-стиле: вывернутая оболочка чуть больше модели
shader_type spatial;
render_mode unshaded, cull_front;
uniform float width = 0.035;
void vertex() {
	VERTEX += NORMAL * width;
}
void fragment() {
	ALBEDO = vec3(0.16, 0.13, 0.21);
}
