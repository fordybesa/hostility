# Mob Variants (Fabric, Minecraft 26.3)

Biome-based variants for hostile Overworld mobs. Milestone 1: variant engine + 12 starter variants.

## Build
Needs JDK 25.
    ./gradlew build          (jar ends up in build/libs/mobvariants-0.1.0.jar)
    ./gradlew runClient      (test in a dev client)

## Testing
After the first launch, edit config/mobvariants/settings.json and set "chance_multiplier" to 100.
Every mob that matches a variant's biome then becomes that variant (its name shows above it).

## Adding / changing variants
Drop .json files into config/mobvariants/. A file can hold one variant object or an array.
Same "id" as a bundled variant = replace it. "enabled": false = remove it.
Bundled examples: src/main/resources/data/mobvariants/variants.json

Abilities: on_hit_effect, aura_effect, leap, death_explosion

## Building without installing anything
Push this folder to a GitHub repository. The Actions tab builds it automatically; download the
"mobvariants-jar" artifact and use mobvariants-0.1.0.jar (not the -sources one).
