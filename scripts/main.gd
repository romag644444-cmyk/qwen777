extends Node3D
## Main — корень сцены: окружение (пол, свет, мир), RNGEngine, UI-слой.

var engine: Node3D
var ui_layer: CanvasLayer

func _ready() -> void:
	_build_world()
	engine = preload("res://scenes/rng_engine.tscn").instantiate()
	engine.name = "RNGEngine"
	add_child(engine)
	ui_layer = preload("res://scenes/ui_layer.tscn").instantiate()
	add_child(ui_layer)

func _build_world() -> void:
	# фон/мир
	var env := WorldEnvironment.new()
	var e := Environment.new()
	e.background_mode = Environment.BG_COLOR
	e.background_color = Color(0.03, 0.03, 0.06)
	e.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	e.ambient_light_color = Color(0.25, 0.25, 0.35)
	e.ambient_light_energy = 0.6
	e.tonemap_mode = Environment.TONE_MAPPER_FILMIC
	env.environment = e
	add_child(env)

	# направленный свет
	var sun := DirectionalLight3D.new()
	sun.rotation_degrees = Vector3(-55, 35, 0)
	sun.light_energy = 0.8
	sun.shadow_enabled = true
	add_child(sun)

	# пол
	var floor_mesh := MeshInstance3D.new()
	var plane := PlaneMesh.new()
	plane.size = Vector2(40, 40)
	floor_mesh.mesh = plane
	var fmat := StandardMaterial3D.new()
	fmat.albedo_color = Color(0.10, 0.10, 0.14)
	fmat.roughness = 0.85
	floor_mesh.material_override = fmat
	add_child(floor_mesh)

	# декоративные колонны по бокам
	for side in [-1, 1]:
		for z in range(0, 3):
			var col := MeshInstance3D.new()
			var cm := CylinderMesh.new()
			cm.top_radius = 0.35
			cm.bottom_radius = 0.45
			cm.height = 7
			col.mesh = cm
			var cmat := StandardMaterial3D.new()
			cmat.albedo_color = Color(0.16, 0.16, 0.22)
			cmat.metallic = 0.4
			col.material_override = cmat
			col.position = Vector3(side * 7.5, 3.5, -6 + z * 6)
			add_child(col)

	# камера
	var cam := Camera3D.new()
	cam.name = "Camera3D"
	cam.position = Vector3(0, 4.0, 11.0)
	cam.rotation_degrees = Vector3(-12, 0, 0)
	cam.fov = 60.0
	add_child(cam)
	cam.current = true

func _unhandled_input(event: InputEvent) -> void:
	if event is InputEventKey and event.pressed and not event.echo:
		match event.keycode:
			KEY_R:
				if engine.state == 0:
					engine.roll()
			KEY_T:
				ui_layer.get_node("UI")._open_upgrade_tree()
	if event is InputEventMouseButton and event.pressed \
			and event.button_index == MOUSE_BUTTON_LEFT \
			and get_viewport().gui_get_hovered() == null:
		if engine.state == 0:
			engine.roll()
