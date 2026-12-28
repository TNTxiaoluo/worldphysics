# Writes the repetitive resources for slanted chopping: OBJ slopes, models, block states, recipes and tags.
$ErrorActionPreference = 'Stop'
$res = Join-Path (Split-Path $PSScriptRoot) 'src\main\resources'
$utf8 = New-Object Text.UTF8Encoding($false)
$inv = [Globalization.CultureInfo]::InvariantCulture

function Save-Text($path, $text) {
    $file = Join-Path $res $path
    [void](New-Item -ItemType Directory -Force (Split-Path $file))
    [IO.File]::WriteAllText($file, $text.Replace("`r`n", "`n"), $utf8)
}
function Save-Json($path, $value) { Save-Text $path (($value | ConvertTo-Json -Depth 8 -Compress) + "`n") }

# Cuts slanted planes out of a cube. Sides are north, east, south, west (clockwise, trunk along y).
Add-Type -TypeDefinition @"
using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;
public static class NotchModel {
    // depth of the cut per unit of height for one, two and three quarters
    static readonly double[] Slope = { 0, 0.5, 1, 2 };
    static double Inside(int side, double[] p) { return side == 0 ? p[2] : side == 1 ? 1 - p[0] : side == 2 ? 1 - p[2] : p[0]; }
    static double Along(int side, double[] p) { return side == 0 ? 1 - p[0] : side == 1 ? 1 - p[2] : side == 2 ? p[0] : p[2]; }
    static double[] Point(int side, double inside, double y, double along) {
        return side == 0 ? new[] { 1 - along, y, inside } : side == 1 ? new[] { 1 - inside, y, 1 - along }
             : side == 2 ? new[] { along, y, 1 - inside } : new[] { inside, y, along };
    }
    static List<double[]> Clip(List<double[]> poly, Func<double[], double> keep) {
        var result = new List<double[]>();
        for (int i = 0; i < poly.Count; i++) {
            var a = poly[i]; var b = poly[(i + 1) % poly.Count];
            double da = keep(a), db = keep(b);
            if (da >= -1e-9) result.Add(a);
            if ((da > 1e-9 && db < -1e-9) || (da < -1e-9 && db > 1e-9)) {
                double t = da / (da - db);
                result.Add(new[] { a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t });
            }
        }
        return result;
    }
    static double[] Cross(double[] a, double[] b, double[] c) {
        double x1 = b[0] - a[0], y1 = b[1] - a[1], z1 = b[2] - a[2], x2 = c[0] - a[0], y2 = c[1] - a[1], z2 = c[2] - a[2];
        return new[] { y1 * z2 - z1 * y2, z1 * x2 - x1 * z2, x1 * y2 - y1 * x2 };
    }
    static string F(double v) { return Math.Round(v, 5).ToString("0.#####", CultureInfo.InvariantCulture); }

    public static string Build(string levels, bool lying) {
        var cut = levels.Select(c => Slope[c - '0']).ToArray();
        var text = new StringBuilder("mtllib notch.mtl\n");
        int vertex = 0, normal = 0;
        foreach (var material in new[] { "end", "side" }) {
            text.Append("usemtl " + material + "\n");
            for (int face = 0; face < 10; face++) {
                // 0-3 bark, 4 bottom, 5 top, 6-9 slopes
                int side = face % 6 % 4;
                if (face >= 6) side = face - 6;
                if ((face < 4) != (material == "side") || (face >= 6 && cut[side] == 0)) continue;
                List<double[]> poly;
                Func<double[], double[]> uv;
                double[] n;
                if (face == 4 || face == 5) {
                    double y = face - 4;
                    poly = new List<double[]> { new[] { 0, y, 0.0 }, new[] { 1, y, 0.0 }, new[] { 1, y, 1.0 }, new[] { 0, y, 1.0 } };
                    uv = q => new[] { q[0], y == 0 ? q[2] : 1 - q[2] };
                    n = new[] { 0, y * 2 - 1, 0 };
                } else {
                    double s = face >= 6 ? cut[side] : 0;
                    poly = new List<double[]> { Point(side, 0, 0, 0), Point(side, 0, 0, 1), Point(side, s, 1, 1), Point(side, s, 1, 0) };
                    uv = q => new[] { Along(side, q), s > 1 ? q[1] * s : q[1] };
                    double len = Math.Sqrt(1 + s * s);
                    var o = Point(side, 0, 0, 0); var q1 = Point(side, 1, 0, 0);
                    n = new[] { (o[0] - q1[0]) / len, s / len, (o[2] - q1[2]) / len };
                }
                for (int other = 0; other < 4; other++) {
                    int w = other;
                    poly = Clip(poly, q => Inside(w, q));
                    if (!(face >= 6 && w == side)) poly = Clip(poly, q => Inside(w, q) - cut[w] * q[1]);
                }
                var corners = new List<double[]>();
                foreach (var q in poly) if (!corners.Any(c => Math.Abs(c[0] - q[0]) + Math.Abs(c[1] - q[1]) + Math.Abs(c[2] - q[2]) < 1e-6)) corners.Add(q);
                double area = 0;
                for (int i = 1; i + 1 < corners.Count; i++) { var c = Cross(corners[0], corners[i], corners[i + 1]); area += c[0] * n[0] + c[1] * n[1] + c[2] * n[2]; }
                if (Math.Abs(area) < 1e-6) continue;
                if (area < 0) corners.Reverse();
                // lying logs: the same shape rolled so that the trunk runs east
                text.Append("vn " + (lying ? F(n[1]) + " " + F(-n[0]) : F(n[0]) + " " + F(n[1])) + " " + F(n[2]) + "\n");
                normal++;
                int first = vertex + 1;
                foreach (var q in corners) {
                    var c = uv(q);
                    text.Append("v " + (lying ? F(q[1]) + " " + F(1 - q[0]) : F(q[0]) + " " + F(q[1])) + " " + F(q[2]) + "\nvt " + F(c[0]) + " " + F(c[1]) + "\n");
                    vertex++;
                }
                for (int i = 1; i + 1 < corners.Count; i += 2) {
                    var ids = new List<int> { 0, i, i + 1 };
                    if (i + 2 < corners.Count) ids.Add(i + 2);
                    text.Append("f " + string.Join(" ", ids.Select(d => (first + d) + "/" + (first + d) + "/" + normal)) + "\n");
                }
            }
        }
        return text.ToString();
    }
}
"@

function Write-Obj($name, $levels, $lying) {
    Save-Text "assets/worldphysics/models/block/$name.obj" ([NotchModel]::Build($levels, $lying))
    Save-Json "assets/worldphysics/models/block/$name.json" ([ordered]@{
            parent = 'minecraft:block/block'; loader = 'neoforge:obj'; model = "worldphysics:models/block/$name.obj"; flip_v = $true
            textures = @{ particle = '#side' }
        })
}

# Same order as LEVELS in NotchedLogBlock.java
$levels = '1000', '2000', '3000', '1100', '1010', '1001', '2100', '2010', '2001', '1200', '1020', '1002', '1110', '1011', '1101', '1111'
Save-Text 'assets/worldphysics/models/block/notch.mtl' "newmtl side`nmap_Kd #side`nnewmtl end`nmap_Kd #end`n"
foreach ($cuts in 1..16) { Write-Obj "notch_$cuts" $levels[$cuts - 1] $false; Write-Obj "notch_${cuts}_lying" $levels[$cuts - 1] $true }

$logs = 'oak_log', 'spruce_log', 'birch_log', 'jungle_log', 'acacia_log', 'dark_oak_log', 'mangrove_log', 'cherry_log', 'crimson_stem', 'warped_stem'
$turn = @{ north = 0; east = 90; south = 180; west = 270 }
foreach ($log in $logs) {
    $textures = [ordered]@{ side = "minecraft:block/$log"; end = "minecraft:block/${log}_top" }
    $variants = [ordered]@{}
    foreach ($cuts in 1..16) {
        foreach ($kind in '', '_lying') {
            Save-Json "assets/worldphysics/models/block/${log}_$cuts$kind.json" ([ordered]@{ parent = "worldphysics:block/notch_$cuts$kind"; textures = $textures })
        }
        foreach ($axis in 'x', 'y', 'z') {
            foreach ($front in 'down', 'up', 'north', 'south', 'west', 'east') {
                $v = [ordered]@{ model = "worldphysics:block/${log}_$cuts" }
                if ($front -eq 'down' -or $front -eq 'up') {
                    if ($axis -ne 'y') {
                        $v.x = if ($front -eq 'down') { 90 } else { 270 }
                        if ($axis -eq 'x') { $v.y = 90 }
                    }
                } else {
                    if ($axis -ne 'y') { $v.model += '_lying' }
                    if ($turn[$front]) { $v.y = $turn[$front] }
                }
                $variants["axis=$axis,cuts=$cuts,front=$front"] = $v
            }
        }
    }
    Save-Json "assets/worldphysics/blockstates/notched_$log.json" ([ordered]@{ variants = $variants })
    Save-Json "assets/worldphysics/models/item/quarter_$log.json" @{ parent = "worldphysics:block/${log}_3" }
    $piece = @{ item = "worldphysics:quarter_$log" }
    Save-Json "data/worldphysics/recipe/$log.json" ([ordered]@{
            type = 'minecraft:crafting_shapeless'; category = 'building'; group = 'worldphysics_logs'
            ingredients = @($piece, $piece, $piece, $piece); result = [ordered]@{ id = "minecraft:$log"; count = 1 }
        })
}

$burning = @($logs | Where-Object { $_ -like '*_log' })
Save-Json 'data/minecraft/tags/block/logs_that_burn.json' @{ values = @($burning | ForEach-Object { "worldphysics:notched_$_" }) }
Save-Json 'data/minecraft/tags/block/logs.json' @{ values = @($logs | Where-Object { $_ -notin $burning } | ForEach-Object { "worldphysics:notched_$_" }) }
$fuel = [ordered]@{}
$burning | ForEach-Object { $fuel["worldphysics:quarter_$_"] = @{ burn_time = 75 } }
Save-Json 'data/neoforge/data_maps/item/furnace_fuels.json' @{ values = $fuel }
"generated $($logs.Count) kinds of wood"
