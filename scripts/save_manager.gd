extends Node
## SaveManager — автосохранение прогресса игрока.

const SAVE_PATH := "user://qwen777_save.json"

var data := {
	"currency": 0,
	"total_rolls": 0,
	"best_rarity": -1,
	"inventory": {},          # item_id -> count
	"upgrades": {},           # upgrade_id -> level
}

func _ready() -> void:
	load_game()

func save_game() -> void:
	var f := FileAccess.open(SAVE_PATH, FileAccess.WRITE)
	if f:
		f.store_string(JSON.stringify(data, "\t"))

func load_game() -> void:
	if not FileAccess.file_exists(SAVE_PATH):
		return
	var f := FileAccess.open(SAVE_PATH, FileAccess.READ)
	if f:
		var parsed = JSON.parse_string(f.get_as_text())
		if typeof(parsed) == TYPE_DICTIONARY:
			data = parsed
			for k in ["currency","total_rolls","best_rarity"]:
				if not data.has(k): data[k] = 0
			for k in ["inventory","upgrades"]:
				if not data.has(k): data[k] = {}

func add_currency(v:int) -> void:
	data.currency = int(data.currency) + v
	save_game()

func spend_currency(v:int) -> bool:
	if int(data.currency) < v:
		return false
	data.currency = int(data.currency) - v
	save_game()
	return true

func add_item(id:String) -> void:
	if not data.inventory.has(id):
		data.inventory[id] = 0
	data.inventory[id] += 1
	data.total_rolls = int(data.total_rolls) + 1
	save_game()

func get_upgrade_level(id:String) -> int:
	return int(data.upgrades.get(id, 0))

func set_upgrade_level(id:String, lvl:int) -> void:
	data.upgrades[id] = lvl
	save_game()
