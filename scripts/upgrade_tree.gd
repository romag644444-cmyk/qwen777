extends Control
## Древо прокачки: узлы с зависимостями, линии связей (Line2D), покупка за валюту.

const NODE_SIZE := Vector2(190, 96)
const COL_X := [140.0, 480.0, 820.0, 1160.0]  # x по тирам
const ROW_Y := 150.0
const GAP_Y := 130.0

var nodes := {}          # id -> PanelContainer
var root_panel: Panel
var lbl_money: Label
var open: bool = false

func _ready() -> void:
	set_anchors_preset(Control.PRESET_FULL_RECT)
	visible = false
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	_build()

func _build() -> void:
	var dim := ColorRect.new()
	dim.color = Color(0, 0, 0, 0.75)
	dim.set_anchors_preset(Control.PRESET_FULL_RECT)
	dim.mouse_filter = Control.MOUSE_FILTER_STOP
	add_child(dim)

	root_panel = Panel.new()
	root_panel.set_anchors_preset(Control.PRESET_CENTER)
	root_panel.custom_minimum_size = Vector2(1460, 720)
	root_panel.position = Vector2(-730, -360)
	var st := StyleBoxFlat.new()
	st.bg_color = Color(0.07, 0.07, 0.11)
	st.set_corner_radius_all(18)
	st.border_color = Color(0.4, 0.4, 0.6)
	st.set_border_width_all(2)
	root_panel.add_theme_stylebox_override("panel", st)
	add_child(root_panel)

	var title := Label.new()
	title.text = "🌳 ДРЕВО ПРОКАЧКИ"
	title.add_theme_font_size_override("font_size", 30)
	title.position = Vector2(30, 16)
	root_panel.add_child(title)

	lbl_money = Label.new()
	lbl_money.add_theme_font_size_override("font_size", 24)
	lbl_money.position = Vector2(1150, 20)
	root_panel.add_child(lbl_money)

	var btn_close := Button.new()
	btn_close.text = "✖ Закрыть"
	btn_close.position = Vector2(1320, 14)
	btn_close.pressed.connect(close)
	root_panel.add_child(btn_close)

	# связи рисуем под узлами
	var lines_node := Control.new()
	lines_node.name = "Lines"
	root_panel.add_child(lines_node)

	# раскладка узлов: группируем по tier, внутри ряда — по индексу
	var by_tier := {}
	for u in GameDB.UPGRADES:
		var t: int = u.tier
		if not by_tier.has(t): by_tier[t] = []
		by_tier[t].append(u)

	var positions := {}
	for t in by_tier.keys():
		var arr: Array = by_tier[t]
		var n := arr.size()
		for i in n:
			var total_h := float(n - 1) * GAP_Y
			var y := 360.0 - total_h / 2.0 + float(i) * (GAP_Y + NODE_SIZE.y)
			positions[arr[i].id] = Vector2(float(t - 1) * 340.0 + 40.0, y)

	for u in GameDB.UPGRADES:
		var p: Vector2 = positions[u.id]
		var node := _make_node(u)
		node.position = p
		root_panel.add_child(node)
		nodes[u.id] = node

	# линии зависимостей
	for u in GameDB.UPGRADES:
		if u.parent == "":
			continue
		var line := Line2D.new()
		var a: Vector2 = positions[u.parent] + Vector2(NODE_SIZE.x, NODE_SIZE.y/2)
		var b: Vector2 = positions[u.id] + Vector2(0, NODE_SIZE.y/2)
		line.points = PackedVector2Array([a, (a+b)/2 + Vector2(0, (b.y-a.y)*0.2), b])
		line.width = 4.0
		line.default_color = Color(0.35, 0.35, 0.5)
		lines_node.add_child(line)

func _make_node(u:Dictionary) -> PanelContainer:
	var panel := PanelContainer.new()
	panel.custom_minimum_size = NODE_SIZE
	var box := VBoxContainer.new()
	box.add_theme_constant_override("separation", 2)
	panel.add_child(box)

	var head := Label.new()
	head.text = "%s %s" % [u.icon, u.name]
	head.add_theme_font_size_override("font_size", 16)
	box.add_child(head)

	var lvl := Label.new()
	lvl.name = "Lvl"
	lvl.add_theme_font_size_override("font_size", 13)
	box.add_child(lvl)

	var desc := Label.new()
	desc.text = u.desc
	desc.add_theme_font_size_override("font_size", 11)
	desc.modulate.a = 0.75
	desc.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	box.add_child(desc)

	var cost := Label.new()
	cost.name = "Cost"
	cost.add_theme_font_size_override("font_size", 14)
	box.add_child(cost)

	var btn := Button.new()
	btn.name = "Buy"
	btn.text = "Купить"
	btn.pressed.connect(_buy.bind(u.id))
	box.add_child(btn)

	panel.name = u.id
	_refresh_node(u)
	return panel

func _is_unlocked(u:Dictionary) -> bool:
	if u.parent == "":
		return true
	return SaveManager.get_upgrade_level(u.parent) > 0

func _buy(id:String) -> void:
	var u: Dictionary = {}
	for x in GameDB.UPGRADES:
		if x.id == id: u = x
	if u.is_empty(): return
	var lvl := SaveManager.get_upgrade_level(id)
	if lvl >= u.max_level or not _is_unlocked(u):
		return
	var price := _price(u, lvl)
	if SaveManager.spend_currency(price):
		SaveManager.set_upgrade_level(id, lvl + 1)
		_refresh_all()

func _price(u:Dictionary, lvl:int) -> int:
	return int(u.cost * pow(2.2, lvl))

func _refresh_node(u:Dictionary) -> void:
	var panel: PanelContainer = nodes[u.id]
	var lvl := SaveManager.get_upgrade_level(u.id)
	var unlocked := _is_unlocked(u)
	panel.get_node("VBoxContainer/Lvl").text = "Уровень: %d/%d" % [lvl, u.max_level]
	var cost_lbl: Label = panel.get_node("VBoxContainer/Cost")
	var btn: Button = panel.get_node("VBoxContainer/Buy")
	if lvl >= u.max_level:
		cost_lbl.text = "МАКС ✦"
		btn.visible = false
	elif not unlocked:
		cost_lbl.text = "🔒 нужен: %s" % _parent_name(u.parent)
		btn.text = "Недоступно"
		btn.disabled = true
	else:
		var price := _price(u, lvl)
		cost_lbl.text = "Цена: %d 💰" % price
		btn.text = "Купить"
		btn.disabled = int(SaveManager.data.currency) < price
	panel.modulate = Color(1,1,1) if unlocked else Color(0.5,0.5,0.55)

func _parent_name(pid:String) -> String:
	for x in GameDB.UPGRADES:
		if x.id == pid: return x.name
	return pid

func _refresh_all() -> void:
	for u in GameDB.UPGRADES:
		_refresh_node(u)
	lbl_money.text = "💰 %s" % _fmt(int(SaveManager.data.currency))

func _fmt(v:int) -> String:
	var s := str(v); var out := ""; var c := 0
	for i in range(s.length()-1, -1, -1):
		out = s[i] + out; c += 1
		if c % 3 == 0 and i > 0: out = " " + out
	return out

func open_tree() -> void:
	visible = true
	open = true
	_refresh_all()

func close() -> void:
	visible = false
	open = false
	queue_free()

func _process(_d: float) -> void:
	if open:
		_refresh_all()

func _unhandled_input(event: InputEvent) -> void:
	if open and event is InputEventKey and event.pressed and event.keycode == KEY_ESCAPE:
		close()
