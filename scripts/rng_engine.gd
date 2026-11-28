extends Node3D
## RNGEngine — сердце игры: 3D-барабан с предметами, физика выпадения,
## драматичные анимации (разгон → прокрутка → слоу-мо → приземление → вспышка редкости).

signal roll_started
signal roll_finished(item:Dictionary, value:int)
signal reel_item_passed(item:Dictionary)
signal state_changed(state:String)

enum State { IDLE, SPIN_UP, REEL, SLOWMO, DROP, LAND, CELEBRATE }

@export var reel_radius: float = 4.0
@export var reel_items_count: int = 24
@export var drop_point := Vector3(0, 1.6, 0)

var state: State = State.IDLE
var rng := RandomNumberGenerator.new()
var current_item: Dictionary = {}
var pending_rerolls: int = 0

# узлы
var reel_pivot: Node3D
var drop_area: Node3D
var item_node: MeshInstance3D
var spotlight: SpotLight3D
var particles: GPUParticles3D
var trail_light: OmniLight3D

func _ready() -> void:
	rng.randomize()
	_build_reel()
	_build_drop_area()
	_build_fx()
	_set_state(State.IDLE)

# ---------------------------------------------------------------------------
# ПОСТРОЕНИЕ СЦЕНЫ БАРАБАНА
# ---------------------------------------------------------------------------
func _build_reel() -> void:
	reel_pivot = Node3D.new()
	reel_pivot.name = "ReelPivot"
	add_child(reel_pivot)
	for i in reel_items_count:
		var ang := TAU * float(i) / float(reel_items_count)
		var it: Dictionary = GameDB.ITEMS[i % GameDB.ITEMS.size()]
		var node := ModelFactory.make_item_node(it)
		node.position = Vector3(cos(ang) * reel_radius, sin(ang) * reel_radius, 0)
		node.rotation.z = ang + PI/2.0
		node.scale = Vector3.ONE * 0.55
		node.set_meta("item", it)
		reel_pivot.add_child(node)

func _build_drop_area() -> void:
	drop_area = Node3D.new()
	drop_area.name = "DropArea"
	add_child(drop_area)
	item_node = ModelFactory.make_item_node(GameDB.ITEMS[0])
	item_node.visible = false
	item_node.position = drop_point
	drop_area.add_child(item_node)
	trail_light = OmniLight3D.new()
	trail_light.light_energy = 0.0
	trail_light.omni_range = 4.0
	drop_area.add_child(trail_light)

func _build_fx() -> void:
	spotlight = SpotLight3D.new()
	spotlight.position = Vector3(0, 7, 2)
	spotlight.rotation_degrees = Vector3(-70, 0, 0)
	spotlight.spot_range = 14.0
	spotlight.spot_angle = 32.0
	spotlight.light_energy = 0.8
	spotlight.shadow_enabled = true
	add_child(spotlight)

	particles = GPUParticles3D.new()
	particles.amount = 200
	particles.lifetime = 1.6
	particles.one_shot = true
	particles.emitting = false
	var mat := ParticleProcessMaterial.new()
	mat.direction = Vector3(0,1,0)
	mat.spread = 65.0
	mat.initial_velocity_min = 3.0
	mat.initial_velocity_max = 9.0
	mat.gravity = Vector3(0,-9.8,0)
	mat.scale_amount_min = 0.05
	mat.scale_amount_max = 0.18
	var ramp := Gradient.new()
	particles.process_material = mat
	var tex_mesh := BoxMesh.new()
	tex_mesh.size = Vector3(0.08,0.08,0.08)
	particles.draw_pass_1 = tex_mesh
	particles.position = drop_point
	add_child(particles)

# ---------------------------------------------------------------------------
# РОЛЛ
# ---------------------------------------------------------------------------
func roll(force_item: Dictionary = {}) -> void:
	if state != State.IDLE:
		return
	current_item = force_item if not force_item.is_empty() else _pick_item()
	pending_rerolls = _upgrade_total("reroll")
	_set_state(State.SPIN_UP)
	roll_started.emit()
	_animate_spin_up()

func reroll_now() -> void:
	if state == State.LAND or state == State.CELEBRATE:
		if pending_rerolls > 0:
			pending_rerolls -= 1
			_finish(false)
			_set_state(State.SPIN_UP)
			_animate_spin_up()

# Взвешенный выбор с учётом удачи и апгрейдов
func _pick_item() -> Dictionary:
	var luck: float = compute_luck()
	var min_idx: int = 0
	if SaveManager.get_upgrade_level("goggles") > 0:
		min_idx = 2 # rare+
	var pool: Array = []
	var total_w: float = 0.0
	for it in GameDB.ITEMS:
		var ri: int = GameDB.rarity_index(it.rarity)
		if ri < min_idx:
			continue
		var w: float = GameDB.RARITIES[it.rarity].weight_base
		# удача усиливает редкие веса нелинейно
		w = pow(w, 1.0 + (luck - 1.0) * 0.9)
		# магнит редкостей
		var lvl_magnet: int = SaveManager.get_upgrade_level("magnet")
		if lvl_magnet > 0 and ri >= 2:
			w *= 1.0 + 0.15 * lvl_magnet
		total_w += w
		pool.append([it, total_w])
	var r := rng.randf() * total_w
	for p in pool:
		if r <= p[1]:
			return p[0]
	return pool.back()[0]

func compute_luck() -> float:
	var flat: float = 1.0
	flat += 0.02 * SaveManager.get_upgrade_level("luck1")
	flat += 0.05 * SaveManager.get_upgrade_level("clover")
	var mult: float = 1.0 + 0.10 * SaveManager.get_upgrade_level("dice")
	return flat * mult

func _upgrade_total(id:String) -> int:
	return SaveManager.get_upgrade_level(id)

# ---------------------------------------------------------------------------
# АНИМАЦИИ ВЫПАДЕНИЯ (главная гордость игры)
# ---------------------------------------------------------------------------
const BASE_SPIN_UP := 0.7
const BASE_REEL := 2.4
const BASE_SLOWMO := 0.9
const BASE_DROP := 0.85
const BASE_CELEBRATE := 1.4

func _speed_factor() -> float:
	return 1.0 - 0.15 * SaveManager.get_upgrade_level("spring")

func _slowmo_bonus() -> float:
	return 0.5 * SaveManager.get_upgrade_level("slowmo")

func _animate_spin_up() -> void:
	reel_pivot.rotation.z = 0.0
	_set_reel_speed(0.0)
	var t := create_tween().set_parallel(true)
	# разгон барабана: ease-in по скорости вращения
	t.tween_method(_set_reel_speed, 0.0, 22.0, BASE_SPIN_UP * _speed_factor()) \
		.set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUAD)
	# камера чуть отъезжает
	if has_node("Camera3D"):
		t.tween_property($Camera3D, "position", Vector3(0, 4.6, 10.5), BASE_SPIN_UP) \
			.set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_CUBIC)
	t.chain().tween_callback(_start_reel)

func _start_reel() -> void:
	_set_state(State.REEL)
	_angle_acc = 0.0
	_last_top_idx = -1
	var dur := BASE_REEL * _speed_factor()
	var t := create_tween()
	t.tween_method(_set_reel_speed, 22.0, 3.0, dur) \
		.set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_CUBIC)
	get_tree().create_timer(dur, true, false, true).timeout.connect(_enter_slowmo)

func _set_reel_speed(v:float) -> void:
	reel_pivot.set_meta("speed", v)

func _process(delta: float) -> void:
	if reel_pivot and reel_pivot.has_meta("speed"):
		var s: float = reel_pivot.get_meta("speed")
		reel_pivot.rotate_z(-s * delta)
		if state == State.REEL or state == State.SLOWMO:
			_check_pass_top(s, delta)

var _angle_acc: float = 0.0
var _last_top_idx: int = -1
func _check_pass_top(speed:float, delta:float) -> void:
	_angle_acc += speed * delta
	var step := TAU / float(reel_items_count)
	if _angle_acc >= step:
		_angle_acc -= step
		var idx := int(fmod((_angle_acc / step) + reel_items_count, reel_items_count))
		if idx != _last_top_idx:
			_last_top_idx = idx
			var child = reel_pivot.get_children()[idx]
			if child.has_meta("item"):
				reel_item_passed.emit(child.get_meta("item"))

func _enter_slowmo() -> void:
	if state == State.IDLE:
		return  # защита от повторного срабатывания таймера после reroll
	_set_state(State.SLOWMO)
	reel_pivot.set_meta("speed", 0.0)
	# находим ноду нужного предмета на барабане и ставим её наверх
	var chosen: Node3D = null
	for c in reel_pivot.get_children():
		if c.get_meta("item").id == current_item.id:
			chosen = c
			break
	if chosen == null:
		chosen = reel_pivot.get_children()[0]
	# доворот барабана, чтобы выбранный предмет оказался вверху (с overshoot-пружинкой)
	var local_ang := atan2(chosen.position.y, chosen.position.x)
	var rot_now := reel_pivot.rotation.z
	var delta_rot: float = wrapf(PI/2.0 - (local_ang + rot_now), -PI, PI)
	var target_rot := rot_now + delta_rot
	var dur := BASE_SLOWMO + _slowmo_bonus()
	get_tree().root.time_scale = 0.25  # глобальное слоу-мо
	var t := create_tween().set_pause_mode(Tween.TWEEN_PAUSE_PROCESS)
	t.tween_property(reel_pivot, "rotation:z", target_rot, dur * 0.7) \
		.set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_BACK)
	t.parallel().tween_property(get_tree().root, "time_scale", 1.0, dur) \
		.set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUAD)
	t.tween_callback(_detach_and_drop.bind(chosen))

func _detach_and_drop(chosen:Node3D) -> void:
	_set_state(State.DROP)
	var it: Dictionary = chosen.get_meta("item")
	current_item = it
	# пересоздаём выпадающий предмет в зоне дропа (в мировых координатах)
	for c in drop_area.get_children():
		if c is MeshInstance3D:
			c.queue_free()
	item_node = ModelFactory.make_item_node(it)
	add_child(item_node)
	item_node.global_position = chosen.global_position + Vector3(0, 0.2, 0)
	chosen.visible = false
	get_tree().create_timer(0.05).timeout.connect(_reveal_reel_and_fall.bind(chosen))

func _reveal_reel_and_fall(chosen:Node3D) -> void:
	chosen.visible = true
	# падение по дуге с быстрым ускорением + кувырок
	var t := create_tween()
	t.set_parallel(true)
	t.tween_property(item_node, "global_position", drop_point, BASE_DROP) \
		.set_ease(Tween.EASE_IN).set_trans(Tween.TRANS_QUART)
	t.tween_property(item_node, "rotation", Vector3(PI*2.5, PI*0.7, 0.3), BASE_DROP) \
		.set_ease(Tween.EASE_IN_OUT).set_trans(Tween.TRANS_LINEAR)
	t.chain().tween_callback(_land)

func _land() -> void:
	_set_state(State.LAND)
	# squash & stretch приземления
	var t := create_tween()
	t.tween_property(item_node, "scale", Vector3(1.35, 0.65, 1.35), 0.09)
	t.tween_property(item_node, "scale", Vector3(0.85, 1.25, 0.85), 0.12)
	t.tween_property(item_node, "scale", Vector3.ONE, 0.18) \
		.set_ease(Tween.EASE_OUT).set_trans(Tween.TRANS_ELASTIC)
	_burst_fx(current_item)
	var delay := 0.5
	if GameDB.rarity_index(current_item.rarity) >= 4:
		delay = 1.0  # легендаркам дают полюбоваться
	_set_state(State.CELEBRATE)
	t.chain_interval(delay)
	t.chain_callback(_finish.bind(true))

func _celebrate_idle_spin() -> void:
	var t := create_tween()
	t.tween_property(item_node, "rotation:y", item_node.rotation.y + TAU, 2.0) \
		.set_ease(Tween.EASE_IN_OUT)

func _finish(commit:bool) -> void:
	get_tree().root.time_scale = 1.0
	if commit:
		var rarity_mult: int = [1,2,4,8,16,32,64,128][GameDB.rarity_index(current_item.rarity)]
		var gold_bonus := 1.0 + 0.25 * SaveManager.get_upgrade_level("golden")
		var value: int = int(current_item.value * rarity_mult * 0.2 * gold_bonus) + int(current_item.value)
		SaveManager.add_item(current_item.id)
		SaveManager.add_currency(value)
		var ri := GameDB.rarity_index(current_item.rarity)
		if ri > int(SaveManager.data.best_rarity):
			SaveManager.data.best_rarity = ri
			SaveManager.save_game()
		roll_finished.emit(current_item, value)
		# эхо крутки — бонусная бесплатная крутка реже
		if SaveManager.get_upgrade_level("echo") > 0 and rng.randf() < 0.25:
			get_tree().create_timer(1.2).timeout.connect(func(): roll())
	_set_state(State.IDLE)

func _burst_fx(item:Dictionary) -> void:
	var glow: Color = GameDB.RARITIES[item.rarity].glow
	particles.color = glow
	trail_light.light_color = glow
	var energy := 0.6 + 0.9 * GameDB.rarity_index(item.rarity)
	trail_light.light_energy = energy
	var ptw := create_tween()
	ptw.tween_property(trail_light, "light_energy", 0.0, 1.2).set_ease(Tween.EASE_OUT)
	particles.restart()
	# вспышка света для высоких редкостей
	if GameDB.rarity_index(item.rarity) >= 3:
		spotlight.light_color = glow
		var stw := create_tween()
		stw.tween_property(spotlight, "light_energy", 6.0, 0.08)
		stw.tween_property(spotlight, "light_energy", 0.8, 0.9).set_ease(Tween.EASE_OUT)

func _set_state(s:State) -> void:
	state = s
	state_changed.emit(state_names[s])

const state_names := ["ОЖИДАНИЕ","РАЗГОН","БАРАБАН","СЛОУ-МО","ПАДЕНИЕ","ПРИЗЕМЛЕНИЕ","СВЕТ"]
