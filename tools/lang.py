#!/usr/bin/env python3
"""Chloride's language table: one source for en_us.json, no_no.json and the settings table in
docs/03_ui_better_grass_spec.md. The Norwegian HUD also supports nn_no and nb_no.

    python3 tools/lang.py          write the lang files + the generated part of the spec, then check widths
    python3 tools/lang.py --check  only check (exit 1 when a label is too wide or a tooltip too long)

Checks (approximate vanilla font widths):
  * "<label>: <longest value>" fits inside a 150 px button (142 px of text room); full-width buttons get 302 px.
  * tooltips stay within 3 lines of vanilla's 170 px tooltip wrap.
Every key exists in both languages by construction; Gradle's checkLang verifies the written files again.
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LANG = os.path.join(ROOT, "src/main/resources/assets/chloride/lang")
SPEC = os.path.join(ROOT, "docs/03_ui_better_grass_spec.md")

# ---------------------------------------------------------------- shared texts
GENERAL = [
    ("modmenu.nameTranslation.chloride", "Chloride", "Chloride"),
    ("modmenu.descriptionTranslation.chloride",
     "Clean-room rendering and performance mod with a classic two-column Video Settings screen, Better Grass and Better Snow.",
     "Egenbygd rendrings- og ytelsesmod med klassisk grafikkmeny i to kolonner, Bedre gress og Bedre snø."),
    ("chloride.version", "Chloride %s", "Chloride %s"),
    ("chloride.minecraft_version", "Minecraft %s", "Minecraft %s"),

    ("chloride.hud.fps", "%s fps", "%s fps"),
    ("chloride.hud.fps_with_low", "%s fps (1%% low: %s)", "%s fps (1%% lav: %s)"),

    ("chloride.screen.video", "Video Settings", "Grafikkinnstillinger"),
    ("chloride.screen.quality", "Quality Settings", "Kvalitetsinnstillinger"),
    ("chloride.screen.details", "Detail Settings", "Detaljinnstillinger"),
    ("chloride.screen.performance", "Performance Settings", "Ytelsesinnstillinger"),
    ("chloride.screen.animations", "Animation Settings", "Animasjonsinnstillinger"),
    ("chloride.screen.other", "Other Settings", "Andre innstillinger"),

    ("chloride.button.shaders", "Shaders...", "Shadere..."),
    ("chloride.button.shaders.tooltip", "Opens Lightshade's shader pack list.", "Åpner shaderpakke-listen i Lightshade."),
    ("chloride.button.quality", "Quality...", "Kvalitet..."),
    ("chloride.button.quality.tooltip", "Better Grass, Better Snow, mipmaps, texture filtering, water and colours.",
     "Bedre gress, Bedre snø, mipmap, teksturfiltrering, vann og farger."),
    ("chloride.button.details", "Details...", "Detaljer..."),
    ("chloride.button.details.tooltip", "Clouds, sky, fog, leaves, dropped items and other small details.",
     "Skyer, himmel, tåke, løv, gjenstander på bakken og andre småting."),
    ("chloride.button.performance", "Performance...", "Ytelse..."),
    ("chloride.button.performance.tooltip", "Chunk building, culling and smoothing. Safe Mode lives here too.",
     "Chunk-bygging, utelating og utjevning. Her finner du også Sikker modus."),
    ("chloride.button.animations", "Animations...", "Animasjoner..."),
    ("chloride.button.animations.tooltip", "Switch animated textures and particles on or off group by group.",
     "Slå animerte teksturer og partikler av eller på, gruppe for gruppe."),
    ("chloride.button.other", "Other...", "Annet..."),
    ("chloride.button.other.tooltip", "FPS counter, autosave, fullscreen, weather, profiler and reset.",
     "FPS-teller, autolagring, fullskjerm, vær, profilering og tilbakestilling."),
    ("chloride.button.all_on", "All ON", "Alle PÅ"),
    ("chloride.button.all_on.tooltip", "Turns every animation group on.", "Slår på alle animasjonsgruppene."),
    ("chloride.button.all_off", "All OFF", "Alle AV"),
    ("chloride.button.all_off.tooltip", "Turns every animation group off (best FPS on slow machines).",
     "Slår av alle animasjonsgruppene (best FPS på trege maskiner)."),
    ("chloride.button.vanilla_screen", "Vanilla Video Settings...", "Vaniljens grafikkmeny..."),
    ("chloride.button.vanilla_screen.tooltip", "Opens Minecraft's own Video Settings screen.",
     "Åpner Minecrafts egen meny for grafikkinnstillinger."),
    ("chloride.button.reset", "Reset Video Settings...", "Tilbakestill grafikk..."),
    ("chloride.button.reset.tooltip", "Puts every Chloride setting back to its default. Asks first.",
     "Setter alle Chloride-innstillinger tilbake til standard. Spør først."),

    ("chloride.reset.title", "Reset Video Settings?", "Tilbakestille grafikkinnstillingene?"),
    ("chloride.reset.message", "Every Chloride setting goes back to its default. Minecraft's own options are kept.",
     "Alle Chloride-innstillinger går tilbake til standard. Minecrafts egne valg beholdes."),
    ("chloride.shaders.missing.title", "No shader loader installed", "Ingen shader-laster installert"),
    ("chloride.shaders.missing.message",
     "Install Lightshade to use shader packs. Chloride's own settings work without it.",
     "Installer Lightshade for å bruke shaderpakker. Chloride sine egne innstillinger virker uten."),
    ("chloride.safe_mode.active", "Safe Mode: Chloride's rendering changes are off", "Sikker modus: Chloride sine grafikkendringer er av"),
    ("chloride.option.unavailable", "Coming in a later version.", "Kommer i en senere versjon."),
    ("chloride.option.needs.anisotropic", "Set Texture Filtering to Anisotropic first.", "Sett Teksturfiltrering til Anisotropisk først."),
    ("chloride.option.needs.smooth_fps", "Turn on Smooth FPS first.", "Slå på Jevn FPS først."),

    ("chloride.value.on", "ON", "PÅ"),
    ("chloride.value.off", "OFF", "AV"),
    ("chloride.value.fast", "Fast", "Rask"),
    ("chloride.value.fancy", "Fancy", "Fin"),
    ("chloride.value.auto", "Auto", "Auto"),
    ("chloride.value.nearest", "Nearest", "Nærmeste"),
    ("chloride.value.bilinear", "Bilinear", "Bilineær"),
    ("chloride.value.trilinear", "Trilinear", "Trilineær"),
    ("chloride.value.vsync", "VSync", "VSync"),
    ("chloride.value.percent", "%s%%", "%s %%"),
    ("chloride.value.blocks", "%s blocks", "%s blokker"),
    ("chloride.value.seconds", "%s s", "%s s"),
    ("chloride.value.minutes", "%s min", "%s min"),
    ("chloride.value.auto_threads", "Auto (%s)", "Auto (%s)"),
]

# ---------------------------------------------------------------- Chloride's own settings
# (json path, type/range, default, values for the width check, EN label, NO label, EN tooltip, NO tooltip)
OPTIONS = [
    ("safeMode", "bool", "false", ["on", "off"], "Safe Mode", "Sikker modus",
     "Turns every Chloride rendering change off. Use it if the game crashes or looks wrong.",
     "Slår av alle Chloride sine grafikkendringer. Bruk den hvis spillet krasjer eller ser feil ut."),

    ("ui.replaceVanillaScreen", "bool", "true", ["on", "off"], "Chloride Menu", "Chloride-meny",
     "ON: Options → Video Settings opens this screen. OFF: Minecraft's own screen opens.",
     "PÅ: Valg → Grafikk åpner denne menyen. AV: Minecrafts egen meny åpnes."),
    ("ui.showTooltips", "bool", "true", ["on", "off"], "Show Tooltips", "Vis hjelpetekst",
     "Shows a short help text like this one when the mouse rests on a button.",
     "Viser en kort hjelpetekst som denne når musa hviler over en knapp."),

    ("lighting.smoothLightingLevel", "int 0–100 (%)", "100", ["100%"], "Smooth Light", "Mykt lys",
     "How dark corners and edges get with Smooth Lighting. 100% looks like vanilla, 0% is flat.",
     "Hvor mørke hjørner og kanter blir med Jevn belysning. 100 % er som vanilje, 0 % er flatt."),
    ("lighting.dynamicLights", "off | fast | fancy", "off", ["off", "fast", "fancy"], "Dynamic Lights", "Dynamisk lys",
     "Held or dropped torches and lanterns light up the area. Fast updates less often.",
     "Fakler og lykter i hånda eller på bakken lyser opp rundt seg. Rask oppdaterer sjeldnere."),

    ("quality.betterGrass", "off | fast | fancy", "fancy", ["off", "fast", "fancy"], "Better Grass", "Bedre gress",
     "Grass covers the sides of grass blocks. Fast: all sides. Fancy: only where the slope continues.",
     "Gress dekker blokksidene. Rask: alle sider. Fin: bare der bakken skrår videre."),
    ("quality.betterGrassDirtPath", "bool", "false", ["on", "off"], "Grass on Paths", "Gress på stier",
     "Better Grass also covers the sides of dirt paths next to grass.",
     "Bedre gress dekker også sidene av jordstier som ligger inntil gress."),
    ("quality.betterSnow", "bool", "false", ["on", "off"], "Better Snow", "Bedre snø",
     "Snow is drawn under flowers, grass, fences and walls that stand next to snow.",
     "Snø tegnes under blomster, gress, gjerder og murer som står inntil snø."),
    ("quality.mipmapType", "nearest | bilinear | trilinear", "nearest", ["nearest", "bilinear", "trilinear"],
     "Mipmap Type", "Mipmap-type",
     "How far-away textures are smoothed. Nearest is sharp, Trilinear is softest.",
     "Hvordan teksturer langt unna glattes. Nærmeste er skarpest, Trilineær er mykest."),
    ("quality.clearWater", "bool", "false", ["on", "off"], "Clear Water", "Klart vann",
     "Water is easier to see through, so lakes and the sea floor show further down.",
     "Vann blir lettere å se gjennom, så du ser bunnen av sjøer og havet lenger ned."),
    ("quality.customColors", "bool", "true", ["on", "off"], "Custom Colors", "Egne farger",
     "Lets resource packs change the colours of grass, leaves, water, sky and fog.",
     "Lar ressurspakker endre fargene på gress, løv, vann, himmel og tåke."),
    ("quality.connectedTextures", "off | fast | fancy", "off", ["off", "fast", "fancy"],
     "Connected Textures", "Koblede teksturer",
     "Glass and bookshelves join into one surface (needs a resource pack). Coming later.",
     "Glass og bokhyller flyter sammen til én flate (krever ressurspakke). Kommer senere."),

    ("details.cloudHeightOffset", "int −64–128 (blocks)", "0", ["+128 blocks"], "Cloud Height", "Skyhøyde",
     "Moves the clouds up or down from their normal height.",
     "Flytter skyene opp eller ned fra vanlig høyde."),
    ("details.sky", "bool", "true", ["on", "off"], "Sky", "Himmel",
     "Draws the sky colour and the sunrise glow. OFF is slightly faster.",
     "Tegner himmelfargen og soloppgangen. AV er litt raskere."),
    ("details.stars", "bool", "true", ["on", "off"], "Stars", "Stjerner", "Draws the stars at night.", "Tegner stjernene om natta."),
    ("details.sunMoon", "bool", "true", ["on", "off"], "Sun & Moon", "Sol og måne", "Draws the sun and the moon.", "Tegner sola og månen."),
    ("details.fog", "bool", "true", ["on", "off"], "Fog", "Tåke",
     "Distance fog that hides the edge of the world. Shaders may draw their own.",
     "Tåke i det fjerne som skjuler kanten av verden. Shadere kan tegne sin egen."),
    ("details.fogStart", "int 10–100 (%)", "80", ["100%"], "Fog Start", "Tåkestart",
     "Where the fog begins, in percent of the render distance.",
     "Hvor tåka begynner, i prosent av synsavstanden."),
    ("details.heldItemTooltips", "bool", "true", ["on", "off"], "Held Item Names", "Navn på gjenstand",
     "Shows the item's name above the hotbar when you switch items.",
     "Viser navnet på gjenstanden over hurtiglinja når du bytter."),
    ("details.droppedItems", "fast | fancy", "fancy", ["fast", "fancy"], "Dropped Items", "Ting på bakken",
     "Fast draws items on the ground as flat pictures. Fancy draws them in 3D.",
     "Rask tegner gjenstander på bakken som flate bilder. Fin tegner dem i 3D."),
    ("details.showCapes", "bool", "true", ["on", "off"], "Capes", "Kapper", "Shows players' capes.", "Viser kappene til spillerne."),
    ("details.swampColors", "bool", "true", ["on", "off"], "Swamp Colors", "Sumpfarger",
     "Gives grass, leaves and water in swamps their darker swamp colour.",
     "Gir gress, løv og vann i sumper den mørkere sumpfargen."),

    ("performance.chunkBuilderThreads", "int 0–32 (0 = auto)", "0", ["Auto (8)", "32"], "Chunk Threads", "Chunk-tråder",
     "How many CPU threads build chunk meshes. Auto uses half your cores (1–8).",
     "Prosessortråder som bygger chunk-modeller. Auto bruker halve kjernene (1–8)."),
    ("performance.smartAnimations", "bool", "true", ["on", "off"], "Smart Animations", "Smarte animasjoner",
     "Only animates textures you can actually see. Saves a lot of time per frame.",
     "Animerer bare teksturer du faktisk ser. Sparer mye tid per bilde."),
    ("performance.chunkCulling", "bool", "true", ["on", "off"], "Chunk Culling", "Chunk-utelating",
     "Skips chunks hidden behind hills and solid ground.",
     "Hopper over chunker som er skjult bak åser og fast grunn."),
    ("performance.fogCulling", "bool", "true", ["on", "off"], "Fog Culling", "Tåke-utelating",
     "Skips chunks that are completely hidden in the fog.",
     "Hopper over chunker som er helt skjult i tåka."),
    ("performance.faceCulling", "bool", "true", ["on", "off"], "Face Culling", "Flate-utelating",
     "Skips block sides that face away from you.",
     "Hopper over blokksider som vender bort fra deg."),
    ("performance.compactBuffers", "bool", "true", ["on", "off"], "Compact Buffers", "Kompakte buffere",
     "Stores terrain in a smaller format: less video memory and faster loading.",
     "Lagrer terrenget i et mindre format: mindre skjermminne og raskere lasting."),
    ("performance.smoothWorld", "bool", "true", ["on", "off"], "Smooth World", "Jevn verden",
     "Spreads world loading over several ticks in single player to avoid lag spikes.",
     "Sprer verdenslasting over flere tikk i enspiller for å unngå hakking."),
    ("performance.smoothFps", "bool", "false", ["on", "off"], "Smooth FPS", "Jevn FPS",
     "Limits chunk uploads per frame for steadier frame times. May load chunks slower.",
     "Begrenser chunk-opplastinger per bilde for jevnere bildetid. Kan laste chunker tregere."),
    ("performance.maxUploadsPerFrame", "int 1–64", "8", ["64"], "Uploads / Frame", "Opplast. / bilde",
     "Chunk uploads allowed per frame when Smooth FPS is on.",
     "Antall chunk-opplastinger per bilde når Jevn FPS er på."),

    ("animations.water", "bool", "true", ["on", "off"], "Water", "Vann", "Animates still and flowing water.", "Animerer stille og rennende vann."),
    ("animations.lava", "bool", "true", ["on", "off"], "Lava", "Lava", "Animates still and flowing lava.", "Animerer stille og rennende lava."),
    ("animations.fire", "bool", "true", ["on", "off"], "Fire", "Flammer", "Animates fire, soul fire and campfire flames.", "Animerer ild, sjeleild og bålflammer."),
    ("animations.portal", "bool", "true", ["on", "off"], "Portal", "Portal", "Animates Nether and End portals.", "Animerer Nether- og End-portaler."),
    ("animations.otherTextures", "bool", "true", ["on", "off"], "Other Textures", "Andre teksturer",
     "All other animated blocks: sea lanterns, prismarine, command blocks and more.",
     "Alle andre animerte blokker: havlykter, prismarin, kommandoblokker og mer."),
    ("animations.smoke", "bool", "true", ["on", "off"], "Smoke", "Røyk", "Smoke from torches, campfires and furnaces.", "Røyk fra fakler, bål og smelteovner."),
    ("animations.rainSplash", "bool", "true", ["on", "off"], "Rain Splash", "Regnsprut", "Splashes where rain hits the ground.", "Sprut der regnet treffer bakken."),
    ("animations.explosions", "bool", "true", ["on", "off"], "Explosions", "Eksplosjoner", "Explosion clouds and flashes.", "Eksplosjonsskyer og -glimt."),
    ("animations.particles", "bool", "true", ["on", "off"], "Other Particles", "Andre partikler",
     "Every other particle: block breaking, potions, redstone dust and more.",
     "Alle andre partikler: knuste blokker, brygg, rødsteinsstøv og mer."),

    ("other.showFps", "bool", "false", ["on", "off"], "Show FPS", "Vis FPS",
     "Shows frames per second in the top left corner, without opening F3.",
     "Viser bilder per sekund øverst til venstre, uten å åpne F3."),
    ("other.autosaveSeconds", "int 30–1800 (s)", "300", ["30 min"], "Autosave", "Autolagring",
     "How often a single-player world saves itself. Vanilla is every 5 minutes.",
     "Hvor ofte en enspillerverden lagrer seg selv. Vanilje er hvert 5. minutt."),
    ("other.weather", "bool", "true", ["on", "off"], "Weather", "Vær",
     "Draws rain and snow. OFF only hides it; the weather still happens.",
     "Tegner regn og snø. AV skjuler det bare; været skjer fortsatt."),
    ("other.debugProfiler", "bool", "false", ["on", "off"], "Debug Profiler", "Feilsøkingsprofil",
     "Shows the frame-time graph and the profiler pie chart in F3.",
     "Viser grafen over bildetid og profileringskaka i F3."),
]

# ---------------------------------------------------------------- vanilla options shown on Chloride's screens
# The button label and values come from vanilla's own lang keys (so they read exactly like Minecraft);
# Chloride adds a tooltip in both languages.
# (id, vanilla Options method, vanilla label key, EN label (for the width check), longest EN value, EN tooltip, NO tooltip)
VANILLA = [
    ("graphics", "graphicsPreset()", "options.graphics", "Graphics", "Fabulous!",
     "Fast, Fancy or Fabulous! sets many options at once. Changing one by hand makes it Custom.",
     "Rask, Fin eller Fabelaktig! setter mange valg på én gang. Endrer du ett selv, blir det Egendefinert."),
    ("smooth_lighting", "ambientOcclusion()", "options.ao", "Smooth Lighting", "ON",
     "Soft shadows in corners and under blocks. Smooth Light sets how strong they are.",
     "Myke skygger i hjørner og under blokker. Mykt lys bestemmer hvor sterke de er."),
    ("gui_scale", "guiScale()", "options.guiScale", "GUI Scale", "Auto",
     "Size of menus and the hotbar. Auto picks the biggest size that fits the window.",
     "Størrelsen på menyer og hurtiglinja. Auto velger den største som får plass i vinduet."),
    ("brightness", "gamma()", "options.gamma", "Brightness", "Moody",
     "How bright dark places look. Moody is vanilla's darkest, Bright lights up caves.",
     "Hvor lyse mørke steder ser ut. Dyster er mørkest, Lys lyser opp huler."),
    ("render_distance", "renderDistance()", "options.renderDistance", "Render Distance", "32 chunks",
     "How far you can see, in chunks. Higher looks better but costs FPS and memory.",
     "Hvor langt du ser, i chunker. Høyere ser bedre ut, men koster FPS og minne."),
    ("max_framerate", "framerateLimit() + enableVsync()", "options.framerateLimit", "Max Framerate", "Unlimited",
     "Caps the frames per second. Far left is VSync, far right is Unlimited.",
     "Setter et tak på bilder per sekund. Helt til venstre er VSync, helt til høyre Ubegrenset."),
    ("view_bobbing", "bobView()", "options.viewBobbing", "View Bobbing", "ON",
     "The camera bobs up and down while you walk.", "Kameraet vugger opp og ned når du går."),
    ("entity_shadows", "entityShadows()", "options.entityShadows", "Entity Shadows", "ON",
     "Round shadows under mobs, players and items.", "Runde skygger under skapninger, spillere og gjenstander."),
    ("attack_indicator", "attackIndicator()", "options.attackIndicator", "Attack Indicator", "Crosshair",
     "Shows when your next hit is fully charged: at the crosshair or the hotbar.",
     "Viser når neste slag er fullt ladet: ved siktet eller ved hurtiglinja."),
    ("dynamic_fov", "fovEffectScale() (ON = 100%, OFF = 0%)", "options.fovEffectScale", "FOV Effects", "100%",
     "The view widens when you sprint, fly or drink speed potions.",
     "Synsfeltet blir bredere når du sprinter, flyr eller drikker fartsbrygg."),
    ("mipmap_levels", "mipmapLevels()", "options.mipmapLevels", "Mipmap Levels", "4",
     "Smooths textures far away. 0 is sharpest, 4 is smoothest.",
     "Glatter teksturer langt unna. 0 er skarpest, 4 er glattest."),
    ("texture_filtering", "textureFiltering()", "options.textureFiltering", "Texture Filtering", "Anisotropic",
     "How textures at a slant are filtered. Anisotropic is sharpest but costs the most.",
     "Hvordan skrå teksturer filtreres. Anisotropisk er skarpest, men koster mest."),
    ("anisotropy", "maxAnisotropyBit()", "options.maxAnisotropy", "Anisotropic Filtering", "16x",
     "Strength of anisotropic filtering. Only used when Texture Filtering is Anisotropic.",
     "Styrken på anisotropisk filtrering. Brukes bare når Teksturfiltrering er Anisotropisk."),
    ("biome_blend", "biomeBlendRadius()", "options.biomeBlendRadius", "Biome Blend", "15x15 (Maximum)",
     "How softly colours blend between biomes. Higher makes chunk building slower.",
     "Hvor mykt farger glir over mellom biomer. Høyere gjør chunk-bygging tregere."),
    ("clouds", "cloudStatus()", "options.renderClouds", "Clouds", "Fancy",
     "Fancy clouds are 3D, Fast clouds are flat, OFF hides them.",
     "Fine skyer er i 3D, raske skyer er flate, AV skjuler dem."),
    ("cloud_range", "cloudRange()", "options.renderCloudsDistance", "Cloud Distance", "128 chunks",
     "How far away clouds are drawn.", "Hvor langt unna skyene tegnes."),
    ("leaves", "cutoutLeaves()", "options.cutoutLeaves", "See-Through Leaves", "ON",
     "See through the gaps in leaves. OFF draws leaves solid and is faster.",
     "Se gjennom hullene i løvet. AV tegner løvet tett og er raskere."),
    ("vignette", "vignette()", "options.vignette", "Show Vignette", "ON",
     "Darkens the screen edges slightly.", "Gjør kantene av skjermen litt mørkere."),
    ("entity_distance", "entityDistanceScaling()", "options.entityDistanceScaling", "Entity Distance", "500%",
     "How far away mobs and items are drawn, relative to normal.",
     "Hvor langt unna skapninger og gjenstander tegnes, i forhold til normalt."),
    ("chunk_fade", "chunkSectionFadeInTime()", "options.chunkFade", "Chunk Fade", "0.75 second(s)",
     "How long new chunks take to fade in.", "Hvor lang tid nye chunker bruker på å tone inn."),
    ("weather_radius", "weatherRadius()", "options.weatherRadius", "Weather Effect Radius", "10",
     "How far around you rain and snow are drawn.", "Hvor langt rundt deg regn og snø tegnes."),
    ("improved_transparency", "improvedTransparency()", "options.improvedTransparency", "Improved Transparency", "ON",
     "Draws glass, water and particles in the right order. Costs FPS.",
     "Tegner glass, vann og partikler i riktig rekkefølge. Koster FPS."),
    ("chunk_builder", "prioritizeChunkUpdates()", "options.prioritizeChunkUpdates", "Chunk Builder", "Semi Blocking",
     "When chunks next to you are rebuilt: Threaded never waits, Blocking waits for them.",
     "Når chunker ved siden av deg bygges på nytt: Trådet venter aldri, Blokkerende venter."),
    ("particles", "particles()", "options.particles", "Particles", "Decreased",
     "How many particles vanilla spawns. Chloride's groups switch off whole kinds.",
     "Hvor mange partikler vanilje lager. Chloride sine grupper slår av hele typer."),
    ("fullscreen", "fullscreen()", "options.fullscreen", "Fullscreen", "ON",
     "Fills the whole screen. Also toggled with F11.", "Fyller hele skjermen. Kan også slås av og på med F11."),
    ("fullscreen_resolution", "Window video mode", "options.fullscreen.resolution", "Fullscreen Resolution", "Current",
     "Screen resolution in fullscreen.", "Skjermoppløsning i fullskjerm."),
    ("vsync", "enableVsync()", "options.vsync", "VSync", "ON",
     "Matches the framerate to the monitor to stop tearing.",
     "Tilpasser bildefrekvensen til skjermen for å unngå riving i bildet."),
]

# ---------------------------------------------------------------- approximate vanilla font widths (advance incl. 1 px)
NARROW = {"i": 2, "l": 3, "t": 4, "I": 4, "f": 5, "k": 5, " ": 4, ".": 2, ",": 2, ":": 2, ";": 2, "!": 2,
          "'": 2, "|": 2, "(": 4, ")": 4, "[": 4, "]": 4, "*": 4, "<": 5, ">": 5, "\"": 4, "`": 3, "@": 7,
          "~": 7, "æ": 7, "Æ": 7, "–": 6, "−": 6, "→": 8, "&": 6}


def width(s):
    return sum(NARROW.get(ch, 6) for ch in s)


def tooltip_lines(s, wrap=170):
    lines, cur = 1, 0
    for word in s.split(" "):
        w = width(word)
        if cur and cur + 4 + w > wrap:
            lines += 1
            cur = w
        else:
            cur = cur + (4 if cur else 0) + w
    return lines


VALUE_TEXT = {g[0].split(".")[-1]: (g[1], g[2]) for g in GENERAL if g[0].startswith("chloride.value.")}
FULL_WIDTH = {"safeMode", "quality.betterGrass"}


def build():
    en, no = {}, {}
    for k, e, n in GENERAL:
        en[k], no[k] = e, n
    for path, _t, _d, _vals, le, ln, te, tn in OPTIONS:
        en["chloride.option." + path], no["chloride.option." + path] = le, ln
        en["chloride.option." + path + ".tooltip"], no["chloride.option." + path + ".tooltip"] = te, tn
    for vid, _m, _key, _l, _v, te, tn in VANILLA:
        en["chloride.vanilla." + vid + ".tooltip"], no["chloride.vanilla." + vid + ".tooltip"] = te, tn
    return en, no


def check(en, no):
    problems = []
    for path, _t, _d, vals, le, ln, _te, _tn in OPTIONS:
        room = 302 if path in FULL_WIDTH else 142
        for lang, label in (("en", le), ("no", ln)):
            for v in vals:
                vt = VALUE_TEXT[v][0 if lang == "en" else 1] if v in VALUE_TEXT else v
                text = f"{label}: {vt}"
                if width(text) > room:
                    problems.append(f"{lang} label too wide ({width(text)} > {room} px): {text}")
    for vid, _m, _key, le, longest, _te, _tn in VANILLA:
        text = f"{le}: {longest}"
        if width(text) > 142:
            # vanilla's own labels scroll inside the button; only reported, not an error
            print(f"note: vanilla label scrolls ({width(text)} px): {text}")
    for k in en:
        if k.endswith(".tooltip") or k in ("chloride.reset.message", "chloride.shaders.missing.message"):
            for lang, d in (("en", en), ("no", no)):
                if tooltip_lines(d[k]) > 3:
                    problems.append(f"{lang} tooltip over 3 lines: {k}")
    for k in en:
        ph_en = sorted(re.findall(r"%(?:\d+\$)?[sd]", en[k]))
        ph_no = sorted(re.findall(r"%(?:\d+\$)?[sd]", no[k]))
        if ph_en != ph_no:
            problems.append(f"placeholders differ: {k}")
    return problems


def md_escape(s):
    return s.replace("|", "\\|")


def spec_table():
    out = ["| JSON-nøkkel (`config/chloride.json`) | Type / område | Standard | EN | NO | Verktøytips EN | Verktøytips NO |",
           "|---|---|---|---|---|---|---|"]
    for path, t, d, _vals, le, ln, te, tn in OPTIONS:
        out.append(f"| `{path}` | {md_escape(t)} | `{d}` | {le} | {ln} | {md_escape(te)} | {md_escape(tn)} |")
    out.append("")
    out.append("Vaniljevalg som vises på Chloride-skjermene (lagres i `options.txt`, ikke i `chloride.json`). "
               "Knappetekst og verdier kommer fra vaniljens egne språknøkler; Chloride legger til verktøytipset "
               "`chloride.vanilla.<id>.tooltip`:")
    out.append("")
    out.append("| id | Vanilje-`Options` | Vaniljens tekstnøkkel | Verktøytips EN | Verktøytips NO |")
    out.append("|---|---|---|---|---|")
    for vid, m, key, _l, _v, te, tn in VANILLA:
        out.append(f"| `{vid}` | `{md_escape(m)}` | `{key}` | {md_escape(te)} | {md_escape(tn)} |")
    return "\n".join(out)


def main():
    en, no = build()
    problems = check(en, no)
    if "--check" not in sys.argv:
        os.makedirs(LANG, exist_ok=True)
        # The FPS overlay also used Norwegian for Nynorsk and Bokmål language packs.
        no_hud = {key: value for key, value in no.items() if key.startswith("chloride.hud.")}
        for name, d in (("en_us.json", en), ("no_no.json", no), ("nn_no.json", no_hud), ("nb_no.json", no_hud)):
            with open(os.path.join(LANG, name), "w", encoding="utf-8") as f:
                json.dump(d, f, ensure_ascii=False, indent="\t")
                f.write("\n")
        if os.path.exists(SPEC):
            with open(SPEC, encoding="utf-8") as f:
                text = f.read()
            start, end = "<!-- BEGIN GENERATED: innstillinger (tools/lang.py) -->", "<!-- END GENERATED -->"
            if start in text and end in text:
                a = text.index(start) + len(start)
                b = text.index(end)
                text = text[:a] + "\n" + spec_table() + "\n" + text[b:]
                with open(SPEC, "w", encoding="utf-8") as f:
                    f.write(text)
        print(f"wrote {len(en)} keys in en_us/no_no and {len(no_hud)} HUD keys in nn_no/nb_no")
    for p in problems:
        print("PROBLEM:", p)
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
