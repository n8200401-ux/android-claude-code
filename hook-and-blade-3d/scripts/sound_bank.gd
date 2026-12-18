extends Node
## Звуки Стрижей. Слои синтезируются один раз в PCM, без файлов и сетевых запросов.
## Частота меняется по ходу ноты, шум пропускается через простой фильтр.

const RATE := 22050
const VOICES := 10
# Начало, длина (с), начальная и конечная частота (Гц), громкость, примесь шума.
const CUES := {
	"hook": [[0, .06, 2400, 680, .42, .35], [.02, .23, 460, 120, .28, .85],
		[.04, .08, 1520, 780, .18, .08], [.09, .1, 1260, 670, .12, .1]],
	"latch": [[0, .08, 820, 170, .38, .28], [.012, .19, 1740, 1620, .14, .04]],
	"steam": [[0, .19, 120, 44, .42, .4], [0, .42, 5600, 320, .52, 1]],
	"slash": [[0, .15, 1150, 6300, .5, 1], [.048, .21, 4400, 650, .33, 1],
		[.066, .11, 820, 390, .082, .18]],
	"hit": [[0, .09, 2900, 350, .49, .92], [0, .21, 210, 62, .46, .3],
		[.015, .27, 1150, 980, .12, .06]],
	"core": [[0, .18, 270, 55, .54, .4], [0, .2, 2700, 690, .46, .88],
		[.01, .45, 1175, 1160, .21, .06], [.04, .39, 1760, 1757, .15, .02]],
	"shot": [[0, .12, 690, 130, .43, .3], [.018, .23, 3700, 310, .33, .96]],
	"gun": [[0, .09, 6100, 2550, .49, 1], [0, .32, 235, 45, .45, .5],
		[.05, .43, 1250, 240, .38, 1], [.14, .4, 420, 86, .19, 1]],
	"stomp": [[0, .33, 150, 36, .65, .24], [.015, .5, 480, 88, .55, .97],
		[.01, .14, 1900, 340, .4, 1], [.16, .52, 120, 42, .19, .4]],
	"roar": [[0, .95, 120, 53, .43, .32], [.04, .88, 239, 95, .25, .36],
		[.06, .83, 369, 130, .2, .34], [.16, 1.04, 620, 100, .63, .98]],
	"hurt": [[0, .15, 1350, 340, .4, 1], [0, .34, 178, 49, .44, .25]],
	"step": [[0, .09, 820, 230, .32, 1], [.01, .09, 153, 72, .22, .52]],
	"land": [[0, .18, 119, 61, .4, .27], [.012, .16, 1700, 230, .44, 1]],
	"talk": [[0, .048, 670, 480, .09, .18]],
	"whisper": [[0, .85, 1560, 470, .18, 1], [.18, .9, 328, 210, .045, .8]],
	"pickup": [[0, .13, 880, 880, .16, 0], [.075, .27, 1318, 1318, .15, .015]],
	"chest": [[0, .12, 340, 100, .36, .6], [.05, .38, 587, 587, .17, 0],
		[.13, .41, 880, 880, .15, 0], [.22, .52, 1175, 1175, .14, 0]],
	"bell": [[0, 1.35, 440, 440, .26, .012], [0, .84, 881, 881, .12, 0],
		[0, .55, 1207, 1207, .1, 0], [.12, 1.4, 659, 659, .13, 0]],
}

static var bank := {}
var voices: Array[AudioStreamPlayer] = []
var last_play := {}
var rng := RandomNumberGenerator.new()
var cursor := 0
var level := 0.7
var wind := AudioStreamPlayer.new()
var air := 0.0

const CACHE := "res://baked/sound.bank"

static func _stream(data: PackedByteArray) -> AudioStreamWAV:
	var stream := AudioStreamWAV.new()
	stream.format = AudioStreamWAV.FORMAT_16_BITS
	stream.mix_rate = RATE
	stream.data = data
	return stream

static func synth(layers: Array, noise: RandomNumberGenerator) -> AudioStreamWAV:
	var count := 0
	for l in layers:
		count = maxi(count, ceili((l[0] + l[1]) * RATE))
	var samples := PackedFloat32Array()
	samples.resize(count)
	for l in layers:
		var start := int(l[0] * RATE)
		var length := int(l[1] * RATE)
		var pitch := float(l[2])
		var bend := (float(l[3]) - pitch) / length
		var gain := float(l[4])
		var mix := float(l[5])
		var phase := 0.0
		var filtered := 0.0
		for i in length:
			var k := 1.0 - float(i) / length
			var env := minf(1.0, i / 70.0) * k * k * gain
			phase += TAU * pitch / RATE
			var cutoff := clampf(pitch * 4.0 / RATE, .012, .92)
			filtered += (noise.randf_range(-1, 1) - filtered) * cutoff
			samples[start + i] += lerpf(sin(phase), filtered * 1.6, mix) * env
			pitch += bend
	var data := PackedByteArray()
	data.resize(count * 2)
	for i in count:
		data.encode_s16(i * 2, int(clampf(samples[i], -1.0, 1.0) * 32767.0))
	return _stream(data)

static func _generate() -> void:
	var noise := RandomNumberGenerator.new()
	noise.seed = 67123
	for key in CUES:
		bank[key] = synth(CUES[key], noise)
	# Ветер: разность двух фильтров, с короткой склейкой конца и начала петли.
	var a := 0.0
	var b := 0.0
	var frames := RATE * 2
	var data := PackedByteArray()
	data.resize(frames * 2)
	for i in frames + 1024:
		var x := noise.randf_range(-1.0, 1.0)
		a += (x - a) * .14
		b += (x - b) * .035
		var sample := (a - b) * 29000
		var offset := (i % frames) * 2
		if i >= frames: sample = lerpf(sample, data.decode_s16(offset), (i - frames) / 1024.0)
		data.encode_s16(offset, int(sample))
	bank.wind = _stream(data)

static func bake() -> Error:
	_generate()
	var samples := {}
	for k in bank: samples[k] = bank[k].data
	var f := FileAccess.open(CACHE, FileAccess.WRITE)
	if not f: return FileAccess.get_open_error()
	f.store_var(samples)
	f.flush()
	var error := f.get_error()
	f.close()
	return error

func _ready() -> void:
	if bank.is_empty() and FileAccess.file_exists(CACHE):
		var f := FileAccess.open(CACHE, FileAccess.READ)
		var samples: Variant = f.get_var() if f else null
		if samples is Dictionary:
			for k in samples:
				if samples[k] is PackedByteArray: bank[k] = _stream(samples[k])
	if not bank.has_all(CUES.keys()) or not bank.has("wind"): _generate()
	var loop: AudioStreamWAV = bank.wind
	loop.loop_mode = AudioStreamWAV.LOOP_FORWARD
	loop.loop_end = loop.data.size() / 2
	wind.stream = loop
	add_child(wind)
	for i in VOICES:
		var voice := AudioStreamPlayer.new()
		add_child(voice)
		voices.append(voice)

func set_level(value: float) -> void:
	level = clampf(value, 0.0, 1.0)
	if is_zero_approx(level): quiet()
	for voice in voices:
		voice.volume_db = linear_to_db(maxf(.0001, level * .62))
		if is_zero_approx(level): voice.stop()

func stop_all() -> void:
	quiet()
	for voice in voices: voice.stop()

func quiet() -> void:
	wind.stop()
	air = 0.0

func flight(dt: float, speed: float) -> void:
	if level <= 0: return
	air = move_toward(air, smoothstep(8.0, 32.0, speed), dt * 3.5)
	if air <= 0:
		if wind.playing: wind.stop()
		return
	wind.volume_db = linear_to_db(maxf(.0001, air * level * .55))
	wind.pitch_scale = .74 + .48 * air
	if not wind.playing: wind.play()

func cue(key: String) -> void:
	if level <= 0 or not bank.has(key): return
	var now := Time.get_ticks_msec()
	# Один акцент на залп дроби или группу осколков.
	if now - int(last_play.get(key, -500)) < (125 if key == "pickup" else 55): return
	last_play[key] = now
	var v := voices[cursor]
	cursor = (cursor + 1) % VOICES
	v.stream = bank[key]
	v.pitch_scale = 1.0 if key in ["chest", "bell", "pickup", "talk"] else rng.randf_range(.94, 1.06)
	v.play()
