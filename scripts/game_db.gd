extends Node
## GameDB — автозагрузка: все предметы (выпадения), редкости, апгрейды древа прокачки.

# ---------------------------------------------------------------------------
# РЕДКОСТИ
# ---------------------------------------------------------------------------
const RARITIES := {
	"common":    {"name":"Обычный",      "color":Color(0.72,0.75,0.78), "glow":Color(0.5,0.55,0.6),   "weight_base":4000.0},
	"uncommon":  {"name":"Необычный",    "color":Color(0.30,0.85,0.40), "glow":Color(0.2,0.9,0.4),    "weight_base":2200.0},
	"rare":      {"name":"Редкий",       "color":Color(0.25,0.55,1.00), "glow":Color(0.3,0.6,1.0),    "weight_base":1200.0},
	"epic":      {"name":"Эпический",    "color":Color(0.72,0.35,1.00), "glow":Color(0.75,0.4,1.0),   "weight_base":550.0},
	"legendary": {"name":"Легендарный",  "color":Color(1.00,0.76,0.15), "glow":Color(1.0,0.8,0.2),    "weight_base":220.0},
	"mythic":    {"name":"Мифический",   "color":Color(1.00,0.30,0.55), "glow":Color(1.0,0.3,0.6),    "weight_base":80.0},
	"divine":    {"name":"Божественный", "color":Color(1.00,0.98,0.85), "glow":Color(1.0,1.0,0.8),    "weight_base":25.0},
	"secret":    {"name":"СЕКРЕТ",       "color":Color(0.05,0.05,0.08), "glow":Color(0.9,0.1,0.9),    "weight_base":6.0},
}

# ---------------------------------------------------------------------------
# ВЫПАДЕНИЯ (18 штук) — модели генерируются процедурно по mesh-примитивам
# kind: box | sphere | cylinder | torus | prism | cone
# ---------------------------------------------------------------------------
const ITEMS := [
	{"id":"stone",     "name":"Камень",              "rarity":"common",    "kind":"sphere",   "value":1,
	 "mat":{"albedo":Color(0.45,0.45,0.48),"rough":0.9,"metal":0.0},
	 "mesh":{"scale":Vector3(0.9,0.75,0.9),"lod":1}, "desc":"Обычный серый камень. Но он твой."},

	{"id":"coin",      "name":"Монета удачи",        "rarity":"common",    "kind":"cylinder", "value":2,
	 "mat":{"albedo":Color(0.85,0.70,0.30),"rough":0.35,"metal":0.8},
	 "mesh":{"scale":Vector3(0.8,0.12,0.8),"lod":2}, "desc":"Орёл — удача, решка — тоже удача."},

	{"id":"cube",      "name":"Кубик",               "rarity":"common",    "kind":"box",      "value":2,
	 "mat":{"albedo":Color(0.9,0.35,0.30),"rough":0.4,"metal":0.1},
	 "mesh":{"scale":Vector3(0.8,0.8,0.8)}, "desc":"Идеальный куб. Почти."},

	{"id":"bottle",    "name":"Пустая бутылка",      "rarity":"common",    "kind":"cylinder", "value":1,
	 "mat":{"albedo":Color(0.55,0.75,0.70),"rough":0.1,"metal":0.0,"transparency":0.4},
	 "mesh":{"scale":Vector3(0.4,1.1,0.4),"lod":2}, "desc":"Кто-то её уже выбросил однажды."},

	{"id":"crystal",   "name":"Кристалл ветра",      "rarity":"uncommon",  "kind":"prism",    "value":5,
	 "mat":{"albedo":Color(0.45,0.95,0.85),"rough":0.05,"metal":0.2,"emissive":Color(0.1,0.5,0.45),"emissive_energy":0.6},
	 "mesh":{"scale":Vector3(0.55,1.0,0.55),"lod":0}, "desc":"Гудит на ветру тонким голосом."},

	{"id":"gear",      "name":"Шестерня мастера",    "rarity":"uncommon",  "kind":"torus",    "value":6,
	 "mat":{"albedo":Color(0.65,0.60,0.55),"rough":0.45,"metal":0.9},
	 "mesh":{"scale":Vector3(0.9,0.9,0.35),"inner_ratio":0.45,"lod":2}, "desc":"Что-то она крутила. Когда-то."},

	{"id":"ring",      "name":"Кольцо старика",      "rarity":"uncommon",  "kind":"torus",    "value":7,
	 "mat":{"albedo":Color(0.80,0.65,0.40),"rough":0.25,"metal":1.0},
	 "mesh":{"scale":Vector3(0.85,0.85,0.25),"inner_ratio":0.6,"lod":2}, "desc":"Пахнет табаком и морем."},

	{"id":"orb_blue",  "name":"Синяя сфера",         "rarity":"rare",      "kind":"sphere",   "value":15,
	 "mat":{"albedo":Color(0.20,0.40,0.95),"rough":0.1,"metal":0.3,"emissive":Color(0.1,0.2,0.8),"emissive_energy":0.8},
	 "mesh":{"scale":Vector3(0.9,0.9,0.9),"lod":2}, "desc":"Тёплая. Внутри что-то пульсирует."},

	{"id":"chalice",   "name":"Серебряный кубок",    "rarity":"rare",      "kind":"cylinder", "value":18,
	 "mat":{"albedo":Color(0.85,0.87,0.90),"rough":0.15,"metal":1.0},
	 "mesh":{"scale":Vector3(0.7,0.9,0.7),"lod":2}, "desc":"Из него пили только победители."},

	{"id":"dodeca",    "name":"Двенадцатигранник",   "rarity":"rare",      "kind":"prism",    "value":20,
	 "mat":{"albedo":Color(0.95,0.55,0.20),"rough":0.3,"metal":0.4,"emissive":Color(0.5,0.25,0.05),"emissive_energy":0.4},
	 "mesh":{"scale":Vector3(0.85,0.85,0.85),"lod":1}, "desc":"Геометрия, которая не должна была выжить."},

	{"id":"amethyst",  "name":"Аметистовый осколок", "rarity":"epic",      "kind":"cone",     "value":50,
	 "mat":{"albedo":Color(0.65,0.25,0.95),"rough":0.05,"metal":0.2,"emissive":Color(0.4,0.1,0.7),"emissive_energy":1.0},
	 "mesh":{"scale":Vector3(0.7,1.2,0.7),"lod":0}, "desc":"Режет пространство под острым углом."},

	{"id":"engine",    "name":"Ядро реактора",       "rarity":"epic",      "kind":"torus",    "value":60,
	 "mat":{"albedo":Color(0.30,0.85,0.95),"rough":0.2,"metal":0.7,"emissive":Color(0.1,0.7,0.9),"emissive_energy":1.4},
	 "mesh":{"scale":Vector3(1.0,1.0,0.4),"inner_ratio":0.5,"lod":2}, "desc":"Гудит в такт твоему сердцу."},

	{"id":"star",      "name":"Осколок звезды",      "rarity":"legendary", "kind":"prism",    "value":150,
	 "mat":{"albedo":Color(1.0,0.85,0.30),"rough":0.1,"metal":0.9,"emissive":Color(1.0,0.8,0.2),"emissive_energy":2.0},
	 "mesh":{"scale":Vector3(0.8,1.1,0.8),"lod":0}, "desc":"Упал с неба специально для тебя."},

	{"id":"crown",     "name":"Корона забытых королей", "rarity":"legendary","kind":"cone",   "value":180,
	 "mat":{"albedo":Color(1.0,0.78,0.20),"rough":0.2,"metal":1.0,"emissive":Color(0.8,0.55,0.1),"emissive_energy":1.2},
	 "mesh":{"scale":Vector3(0.95,0.9,0.95),"lod":1}, "desc":"Никто не помнил, кому она. Теперь помнят."},

	{"id":"phoenix_egg","name":"Яйцо феникса",       "rarity":"mythic",    "kind":"sphere",   "value":500,
	 "mat":{"albedo":Color(1.0,0.40,0.15),"rough":0.15,"metal":0.4,"emissive":Color(1.0,0.3,0.05),"emissive_energy":2.5},
	 "mesh":{"scale":Vector3(0.8,1.05,0.8),"lod":2}, "desc":"Оно дышит. Медленно и очень горячо."},

	{"id":"void_prism","name":"Призма Пустоты",      "rarity":"mythic",    "kind":"prism",    "value":650,
	 "mat":{"albedo":Color(0.15,0.05,0.25),"rough":0.02,"metal":0.6,"emissive":Color(0.6,0.0,0.9),"emissive_energy":2.2},
	 "mesh":{"scale":Vector3(0.75,1.15,0.75),"lod":0}, "desc":"Свет, попавший внутрь, не выходит наружу."},

	{"id":"heart_of_god","name":"Серце Бога",        "rarity":"divine",    "kind":"sphere",   "value":2500,
	 "mat":{"albedo":Color(1.0,1.0,0.95),"rough":0.05,"metal":0.3,"emissive":Color(1.0,1.0,0.85),"emissive_energy":4.0},
	 "mesh":{"scale":Vector3(0.95,0.95,0.95),"lod":3}, "desc":"Бьётся раз в тысячу лет. Ты услышал этот раз."},

	{"id":"qwen_core", "name":"QWEN-CORE",           "rarity":"secret",    "kind":"box",      "value":10000,
	 "mat":{"albedo":Color(0.02,0.02,0.04),"rough":0.05,"metal":1.0,"emissive":Color(0.9,0.1,0.9),"emissive_energy":3.5},
	 "mesh":{"scale":Vector3(1.0,1.0,1.0)}, "desc":"...ты не должен был это найти. Поздравляю."},
]

# ---------------------------------------------------------------------------
# ДРЕВО ПРОКАЧКИ — узлы с зависимостями (parent_id)
# type: luck_flat | luck_mult | weight_rarity | fast_roll | x2_value | auto_roll
#       | extra_anim | reroll | min_rarity | echo
# ---------------------------------------------------------------------------
const UPGRADES := [
	# --- корневая ветка удачи
	{"id":"luck1","tier":1,"parent":"","name":"Подкова","icon":"🧲","cost":50,"max_level":5,
	 "type":"luck_flat","per_level":0.02,"desc":"+2% удачи за уровень"},
	{"id":"clover","tier":1,"parent":"","name":"Клевер","icon":"🍀","cost":80,"max_level":3,
	 "type":"luck_flat","per_level":0.05,"desc":"+5% удачи за уровень"},

	# --- вторая линия
	{"id":"dice","tier":2,"parent":"luck1","name":"Игральная кость","icon":"🎲","cost":250,"max_level":4,
	 "type":"luck_mult","per_level":0.10,"desc":"+10% к общей удаче (умножительно)"},
	{"id":"magnet","tier":2,"parent":"luck1","name":"Магнит редкостей","icon":"🧲","cost":300,"max_level":3,
	 "type":"weight_rarity","target":["rare","epic","legendary","mythic","divine","secret"],"per_level":0.15,
	 "desc":"+15% веса редких и выше за уровень"},
	{"id":"goggles","tier":2,"parent":"clover","name":"Очки предвидения","icon":"🥽","cost":400,"max_level":1,
	 "type":"min_rarity","per_level":"rare","desc":"Обычные предметы больше не выпадают"},

	# --- третья линия: скорость / авто
	{"id":"spring","tier":3,"parent":"dice","name":"Пружина барабана","icon":"🌀","cost":800,"max_level":3,
	 "type":"fast_roll","per_level":0.15,"desc":"-15% длительности прокрутки за уровень"},
	{"id":"clockwork","tier":3,"parent":"magnet","name":"Автокрутилка","icon":"⚙️","cost":1500,"max_level":1,
	 "type":"auto_roll","per_level":1,"desc":"Автоматические крутки каждые 6 секунд"},
	{"id":"slowmo","tier":3,"parent":"goggles","name":"Замедление судьбы","icon":"⏳","cost":1200,"max_level":2,
	 "type":"extra_anim","per_level":0.5,"desc":"+0.5с драматичного слоу-мо перед финалом"},

	# --- четвёртая линия: вершина
	{"id":"golden","tier":4,"parent":"spring","name":"Золотые пальцы","icon":"👑","cost":4000,"max_level":3,
	 "type":"x2_value","per_level":0.25,"desc":"+25% ценности всех находок"},
	{"id":"reroll","tier":4,"parent":"clockwork","name":"Перезапись рока","icon":"♻️","cost":6000,"max_level":2,
	 "type":"reroll","per_level":1,"desc":"+1 бесплатный повторный ролл за крутку"},
	{"id":"echo","tier":4,"parent":"slowmo","name":"Эхо крутки","icon":"🔮","cost":8000,"max_level":1,
	 "type":"echo","per_level":1,"desc":"Каждая крутка оставляет эхо — бонусный ролл вдвое дешевле"},
]

const LUCK_BASE := 1.0

func get_item(id:String) -> Dictionary:
	for it in ITEMS:
		if it.id == id:
			return it
	return {}

func rarity_order() -> Array:
	return ["common","uncommon","rare","epic","legendary","mythic","divine","secret"]

func rarity_index(r:String) -> int:
	return rarity_order().find(r)
