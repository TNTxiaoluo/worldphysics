# Writes the repetitive resources for slanted chopping: block states, item models, recipes and tags.
$ErrorActionPreference = 'Stop'
$res = Join-Path (Split-Path $PSScriptRoot) 'src\main\resources'
$utf8 = New-Object Text.UTF8Encoding($false)

function Save-Json($path, $value) {
    $file = Join-Path $res $path
    [void](New-Item -ItemType Directory -Force (Split-Path $file))
    [IO.File]::WriteAllText($file, ($value | ConvertTo-Json -Depth 8 -Compress) + "`n", $utf8)
}

# Same as in Chopping.java
$logs = 'oak_log', 'spruce_log', 'birch_log', 'jungle_log', 'acacia_log', 'dark_oak_log', 'mangrove_log', 'cherry_log', 'pale_oak_log', 'poplar_log', 'crimson_stem', 'warped_stem'
$burning = @($logs | Where-Object { $_ -like '*_log' })
$cut = [ordered]@{ variants = [ordered]@{ '' = @{ 'fabric:type' = 'worldphysics:slanted' } } }

Save-Json 'assets/worldphysics/blockstates/slanted_block.json' $cut
Save-Json 'assets/worldphysics/items/quarter_block.json' @{ model = @{ type = 'worldphysics:quarter' } }
Save-Json 'data/worldphysics/recipe/quarter_block.json' @{ type = 'worldphysics:quarter_block' }
foreach ($log in $logs) {
    Save-Json "assets/worldphysics/blockstates/notched_$log.json" $cut
    Save-Json "assets/worldphysics/items/quarter_$log.json" @{ model = [ordered]@{ type = 'worldphysics:quarter'; of = "minecraft:$log" } }
    $piece = "worldphysics:quarter_$log"
    Save-Json "data/worldphysics/recipe/$log.json" ([ordered]@{
            type = 'minecraft:crafting_shapeless'; category = 'building'; group = 'worldphysics_logs'
            ingredients = @($piece, $piece, $piece, $piece); result = [ordered]@{ id = "minecraft:$log"; count = 1 }
        })
}

Save-Json 'data/minecraft/tags/block/logs_that_burn.json' @{ values = @($burning | ForEach-Object { "worldphysics:notched_$_" }) }
Save-Json 'data/minecraft/tags/block/logs.json' @{ values = @($logs | Where-Object { $_ -notin $burning } | ForEach-Object { "worldphysics:notched_$_" }) }
Save-Json 'data/worldphysics/tags/block/notched.json' @{ values = @($logs | ForEach-Object { "worldphysics:notched_$_" }) }
"generated $($logs.Count) kinds of wood"