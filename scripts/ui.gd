extends Control
## UI — HUD поверх 3D-сцены: валюта, удача, кнопка крутки, текущая фаза анимации,
## тикер барабана, карточка выпавшего предмета, история и кнопка древа прокачки.

@onready var engine: Node3D = $"../RNGEngine"

var lbl_currency: Label
var lbl_luck: Label
var lbl_rolls: Label
var lbl_state: Label
var btn_roll: Button
var btn_tree: Button
var ticker: Label
var card: PanelContainer
var card_title: Label
var card_rarity: Label
var card_value: Label
var card_desc: Label
var history_box: VBoxContainer
var toast: Label
var upgrade_panel: Control

func _ready() -> void:
	_build_layout()
	engine.roll_started.connect(_on_roll_started)
	engine.roll_finished.connect(_on_roll_finished)
	engine.reel_item_passed.connect(_on_item_passed)
	engine.state_changed.connect(func(s): lbl_state.text = "Фаза: " + s)
	set_process(true)

func _process(_d: float) -> void:
	lbl_currency.text = "💰 %s" % _fmt(int(SaveManager.data.currency))
	lbl_luck.text = "🍀 Удача: x%.2f" % engine.compute_luck()
	lbl_rolls.text = "Круток: %s" % _fmt(int(SaveManager.data.total_rolls))

func _fmt(v:int) -> String:
	var s := str(v)
	var out := ""
	var c := 0
	for i in range(s.length()-1, -1, -1):
		out = s[i] + out
		c += 1
		if c % 3 == 0 and i > 0:
			out = " " + out
	return out

# ---------------------------------------------------------------------------
func _build_layout() -> void:
	# верхняя панель
	var top := HBoxContainer.new()
	top.set_anchors_preset(Control.PRESET_TOP_WIDE)
	top.position = Vector2(16, 10)
	add_child(top)
	lbl_currency = _mk_label("💰 0", 26)
	top.add_child(lbl_currency)
	top.add_child(_spacer(30))
	lbl_luck = _mk_label("🍀 Удача: x1.00", 20)
	top.add_child(lbl_luck)
	top.add_child(_spacer(30))
	lbl_rolls = _mk_label("Круток: 0", 20)
	top.add_child(lbl_rolls)

	lbl_state = _mk_label("Фаза: ОЖИДАНИЕ", 18)
	lbl_state.set_anchors_preset(Control.PRESET_TOP_RIGHT)
	lbl_state.position = Vector2(-260, 14)
	lbl_state.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT
	add_child(lbl_state)

	# тикер предметов под барабаном
	ticker = _mk_label("", 30)
	ticker.set_anchors_preset(Control.PRESET_CENTER_TOP)
	ticker.position = Vector2(-200, 70)
	ticker.custom_minimum_size = Vector2(400, 40)
	ticker.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	ticker.modulate.a = 0.0
	add_child(ticker)

	# нижняя панель: кнопки + история
	var bottom := HBoxContainer.new()
	bottom.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
	bottom.position = Vector2(16, -90)
	bottom.add_theme_constant_override("separation", 14)
	add_child(bottom)

	btn_roll = Button.new()
	btn_roll.text = "🎲 КРУТИТЬ  (R)"
	btn_roll.custom_minimum_size = Vector2(240, 70)
	btn_roll.add_theme_font_size_override("font_size", 24)
	btn_roll.pressed.connect(_on_roll_pressed)
	bottom.add_child(btn_roll)

	btn_tree = Button.new()
	btn_tree.text = "🌳 ДРЕВО ПРОКАЧКИ"
	btn_tree.custom_minimum_size = Vector2(220, 70)
	btn_tree.add_theme_font_size_override("font_size", 18)
	btn_tree.pressed.connect(_open_upgrade_tree)
	bottom.add_child(btn_tree)

	history_box = VBoxContainer.new()
	history_box.set_anchors_preset(Control.PRESET_BOTTOM_RIGHT)
	history_box.position = Vector2(-320, -220)
	history_box.custom_minimum_size = Vector2(300, 200)
	add_child(history_box)
	var hlbl := _mk_label("Последние находки:", 16)
	hlbl.modulate.a = 0.7
	history_box.add_child(hlbl)

	# карточка предмета
	card = PanelContainer.new()
	card.set_anchors_preset(Control.PRESET_CENTER)
	card.position = Vector2(-180, -40)
	card.custom_minimum_size = Vector2(360, 150)
	card.visible = false
	var style := StyleBoxFlat.new()
	style.bg_color = Color(0.08, 0.08, 0.12, 0.92)
	style.set_corner_radius_all(14)
	style.set_border_width_all(3)
	card.add_theme_stylebox_override("panel", style)
	add_child(card)
	var cv := VBoxContainer.new()
	card.add_child(cv)
	card_title = _mk_label("", 26)
	cv.add_child(card_title)
	card_rarity = _mk_label("", 18)
	cv.add_child(card_rarity)
	card_value = _mk_label("", 18)
	cv.add_child(card_value)
	card_desc = _mk_label("", 14)
	card_desc.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	card_desc.custom_minimum_size = Vector2(340, 0)
	card_desc.modulate.a = 0.8
	cv.add_child(card_desc)

	toast = _mk_label("", 22)
	toast.set_anchors_preset(Control.PRESET_CENTER_TOP)
	toast.position = Vector2(-200, 130)
	toast.custom_minimum_size = Vector2(400, 30)
	toast.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	toast.modulate.a = 0
	add_child(toast)

func _mk_label(t:String, size:int) -> Label:
	var l := Label.new()
	l.text = t
	l.add_theme_font_size_override("font_size", size)
	return l

func _spacer(w:int) -> Control:
	var c := Control.new()
	c.custom_minimum_size = Vector2(w, 0)
	return c

# ---------------------------------------------------------------------------
func _on_roll_pressed() -> void:
	if engine.state == 0:  # IDLE
		engine.roll()

func _on_roll_started() -> void:
	card.visible = false
	_show_toast("Крутим...")

func _on_item_passed(item:Dictionary) -> void:
	var col: Color = GameDB.RARITIES[item.rarity].color
	ticker.text = item.name
	ticker.add_theme_color_override("font_color", col)
	var tw := create_tween()
	ticker.modulate.a = 1.0
	tw.tween_property(ticker, "modulate:a", 0.0, 0.35)

func _on_roll_finished(item:Dictionary, value:int) -> void:
	var rar: Dictionary = GameDB.RARITIES[item.rarity]
	card_title.text = item.name
	card_title.add_theme_color_override("font_color", rar.color)
	card_rarity.text = "✦ %s ✦" % rar.name
	card_rarity.add_theme_color_override("font_color", rar.color)
	card_value.text = "+%d 💰" % value
	card_desc.text = item.desc
	card.visible = true
	card.pivot_offset = Vector2(180, 75)
	card.scale = Vector2(0.6, 0.6)
	var tw := create_tween()
	tw.tween_property(card, "scale", Vector2.ONE, 0.4).set_trans(Tween.TRANS_ELASTIC).set_ease(Tween.EASE_OUT)
	var st: StyleBoxFlat = card.get_theme_stylebox("panel")
	st.border_color = rar.color
	st.shadow_color = Color(rar.glow, 0.35)
	st.shadow_size = 24 if GameDB.rarity_index(item.rarity) >= 4 else 8
	# добавляем в историю
	var hl := _mk_label("%s  (+%d)" % [item.name, value], 15)
	hl.add_theme_color_override("font_color", rar.color)
	history_box.add_child(hl)
	while history_box.get_child_count() > 8:
		history_box.get_child(1).queue_free()
		break
	if GameDB.rarity_index(item.rarity) >= 5:
		_show_toast("!!! %s !!!" % rar.name.to_upper())

func _show_toast(t:String) -> void:
	toast.text = t
	toast.modulate.a = 1.0
	var tw := create_tween()
	tw.tween_interval(1.4)
	tw.tween_property(toast, "modulate:a", 0.0, 0.6)

func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouseButton and event.pressed and event.button_index == MOUSE_BUTTON_LEFT:
		pass  # клики по 3D обрабатывает main

func _open_upgrade_tree() -> void:
	if is_instance_valid(upgrade_panel):
		upgrade_panel.queue_free()
	upgrade_panel = preload("res://scenes/upgrade_tree.tscn").instantiate()
	get_parent().add_child(upgrade_panel)
	upgrade_panel.open_tree()
