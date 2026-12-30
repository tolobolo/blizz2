"""Writes assets/minecraft/items/echo_shard.json: picks our textures for the echo shards that are our items.

Our items are echo shards with custom_model_data strings [id] (heart, gem_cycler) or [id, stage] (gems,
stage = alive / cracked / dead). Any other echo shard keeps the vanilla look.
Run after adding a gem or item:  python3 -I tools/gen_item_models.py
The models (assets/blizz_smp/models/item/<name>.json) and textures must exist.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "src/main/resources/assets"
GEMS = ["strength_gem", "speed_gem", "buff_gem", "gravity_gem", "fire_gem", "void_gem", "shadow_gem", "village_gem", "vampire_gem", "turtle_gem", "heart_gem", "archer_gem", "ice_gem", "vitality_gem", "undead_gem", "storm_gem", "explosion_gem"]   # keep in step with Gems.ALL
ITEMS = ["heart", "gem_cycler", "void_dagger"]   # void_dagger: show only (VoidDagger.dagger())
STAGES = ["alive", "cracked", "dead"]


def model(name):
    return {"type": "minecraft:model", "model": f"blizz_smp:item/{name}"}


def main():
    cases = []
    for gem in GEMS:
        cases.append({
            "when": gem,
            "model": {
                "type": "minecraft:select",
                "property": "minecraft:custom_model_data",
                "index": 1,
                "cases": [{"when": stage, "model": model(f"{gem}_{stage}")} for stage in STAGES[1:]],
                "fallback": model(f"{gem}_alive"),
            },
        })
    for item in ITEMS:
        cases.append({"when": item, "model": model(item)})
    definition = {
        "model": {
            "type": "minecraft:select",
            "property": "minecraft:custom_model_data",
            "index": 0,
            "cases": cases,
            "fallback": {"type": "minecraft:model", "model": "minecraft:item/echo_shard"},
        }
    }
    out = ROOT / "minecraft/items/echo_shard.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(definition, indent=2) + "\n")
    print("wrote", out)
    for gem in GEMS:
        for stage in STAGES:
            assert (ROOT / f"blizz_smp/models/item/{gem}_{stage}.json").exists(), f"missing model {gem}_{stage}"
    for item in ITEMS:
        assert (ROOT / f"blizz_smp/models/item/{item}.json").exists(), f"missing model {item}"


if __name__ == "__main__":
    main()
