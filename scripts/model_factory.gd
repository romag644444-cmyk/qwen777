class_name ModelFactory
## Генерирует 3D-модели предметов из примитивов Godot (без внешних ассетов —
## всё работает сразу после клонирования репозитория).

static func make_mesh(item:Dictionary) -> Mesh:
	var kind:String = item.get("kind","box")
	var m = null
	match kind:
		"box":
			var b := BoxMesh.new()
			b.size = Vector3.ONE * 0.9
			m = b
		"sphere":
			var s := SphereMesh.new()
			s.radius = 0.5
			s.height = 1.0
			s.radial_segments = 32
			s.rings = 16
			m = s
		"cylinder":
			var c := CylinderMesh.new()
			c.top_radius = 0.4
			c.bottom_radius = 0.45
			c.height = 0.9
			c.sections = 24
			m = c
		"torus":
			var t := TorusMesh.new()
			t.inner_radius = 0.32
			t.outer_radius = 0.55
			t.rings = 24
			t.ring_segments = 12
			m = t
		"cone":
			var cn := PrismMesh.new()
			cn.size = Vector3(0.8, 1.0, 0.8)
			m = cn
		"prism":
			var p := CylinderMesh.new()
			p.top_radius = 0.02
			p.bottom_radius = 0.5
			p.height = 1.1
			p.sections = 6
			m = p
		_:
			m = BoxMesh.new()
	# масштаб из описания предмета
	var sc:Vector3 = item.get("mesh",{}).get("scale",Vector3.ONE)
	if m is BoxMesh:
		(m as BoxMesh).size *= sc
	elif m is SphereMesh:
		(m as SphereMesh).radius = 0.5 * sc.x
		(m as SphereMesh).height = sc.y
	elif m is CylinderMesh:
		var cm := m as CylinderMesh
		if item.kind == "prism":
			cm.bottom_radius = 0.5 * sc.x
			cm.top_radius = 0.02
		else:
			cm.bottom_radius = 0.45 * sc.x
			cm.top_radius = 0.4 * sc.x
		cm.height = 0.9 * sc.y
	elif m is TorusMesh:
		var tm := m as TorusMesh
		tm.outer_radius = 0.55 * sc.x
		var ratio:float = item.get("mesh",{}).get("inner_ratio",0.58)
		tm.inner_radius = tm.outer_radius * ratio
	return m

static func make_material(item:Dictionary) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	var d:Dictionary = item.get("mat",{})
	mat.albedo_color = d.get("albedo",Color.WHITE)
	mat.metallic = d.get("metal",0.0)
	mat.roughness = d.get("rough",0.5)
	if d.has("emissive"):
		mat.emission_enabled = true
		mat.emission = d.emissive
		mat.emission_energy_multiplier = d.get("emissive_energy",1.0)
	if d.has("transparency"):
		mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
		var c := mat.albedo_color
		c.a = 1.0 - d.transparency
		mat.albedo_color = c
	return mat

static func _mat_roughness(_m,_v)->void:
	pass

static func make_item_node(item:Dictionary) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = make_mesh(item)
	mi.material_override = make_material(item)
	return mi
