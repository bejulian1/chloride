# Lightshade på Chloride API v1.1

Lightshade 0.0.2 bruker v1-kroken `selectPipeline` på Chloride i Minecraft 26.3 på Fabric. Denne spesifikasjonen beskriver kontrakten for neste adapter på API v1.1, med direkte binding av kompilerte terrengpipelines. `ChlorideApi.get().version()` returnerer fortsatt hovedversjon `1`, og eksisterende v1-kroker kan brukes uendret.

## Oppstart og meny

1. Flytt Sodium fra `depends` til `suggests` i Lightshades manifest. Deklarer også Chloride som valgfri. Bygg begge adapterne med kompileringstilgang til hver sin backend. Distribuer bare Lightshades egne klasser.
2. Velg backend før backendspesifikke mixins anvendes. En klient med bare `chloride` bruker Chloride-adapteren etter kontroll av `ChlorideApi.get().version() == 1`. Bare en støttet Sodium-versjon aktiverer Sodium-adapteren og `SodiumRenderMixin`. Ved manglende backend eller ukjent API-versjon starter klienten med shaderne avslått og en forklaring i pakkemenyen. Med begge renderere installert stopper Fabric oppstarten gjennom Chlorides `breaks`. Hvis pakken overstyrer dette, skal begge Lightshade-adapterne forbli inaktive.
3. Hold referanser til Sodium og Chloride i egne adapterklasser. Felles initialisering, typer i felt og metodesignaturer og mixin-pluginen skal kunne lastes med hver backend alene. Begrens `sodium:config_api_user` til Sodium-integrasjonen. En klient med Chloride oppdager menyen via følgende oppføring under `entrypoints` i Lightshades manifest.

```json
"chloride:shader_menu": ["no.julian.lightshade.integration.ChlorideMenu"]
```

`ChlorideMenu` implementerer `no.chloride.api.ShaderMenuProvider` med offentlig tom konstruktør. `name()` returnerer `Component.literal("Lightshade")`. `open(Screen parent)` videresender samme skjerm til `LightshadeClient.openMenu(parent)`. Test at «Ferdig» returnerer til akkurat denne forekomsten. Chloride prøver Fabric-tilbyderne først og den offentlige statiske metoden som reserve når Lightshade er lastet.

## Terreng, skygger og reload

- Registrer én `TerrainShaderHook` på rendertråden når en pakke er klar. Bruk lag, steg, `multiDraw` og `TerrainPass.formatId()` fra det aktuelle trekket som nøkkel for programvarianten. Format-ID-en følger det aktive vertexformatet og kan endres under kjøring. Skill mellom klassisk transparens og de tre OIT-stegene.
- Chloride spør først `selectCompiledPipeline(TerrainPass, RenderPipeline)`. Lightshade kan returnere en ferdigkompilert `CompiledRenderPipeline`, for eksempel et program fra pakkens egen `ShaderSource`. Chloride binder den direkte og hopper over `selectPipeline`. Dermed kan adapteren levere programmet uten en mixin i `RenderSystem.getCompiledPipelineNullable`. Standardimplementasjonen returnerer `null` og lar Chloride kalle v1-metoden `selectPipeline(pass, original)`. Returnerer også den `null`, brukes opprinnelig pipeline.
- Bevar dybdetest, culling, blending, mål, topologi og bindingslayout fra originalen. Etter at Chloride har bundet valgt pipeline og sine egne ressurser, binder Lightshade pakkens teksturer og uniformbuffere i `afterBind`. Bevar opak farge- og dybdekopi etter lukket skrivepass. Kall `setTerrainShaderHook(null)` ved deaktivering.
- Hent binding 0 fra `terrainFormat().vertexFormat()` og tilpass seksjonsdata til trekket. Multidraw bruker seksjonsorigo og innfasing i binding 1, separate trekk bruker seksjonsuniform. La `PackShaderSource.getInclude` lese Chlorides oppgitte `glslInclude()` gjennom ressurssystemet. Bytt Sodium-includes i pakkenes terrengvertex, fragmentprogram og begge skyggevertexvariantene. Bruk `chl_position()`, `chl_uv()`, `chl_color()`, `chl_light()` og `chl_fade()`. Les alfa og cutout fra laget/materialet. Test `block28` først og `compact` når det leveres.
- Erstatt Sodium-regionrefleksjonen i `ShadowMaps`. For hver kaskade binder Lightshade skyggepipeline og egne uniformer og kaller `api.shadowTerrain().draw(renderPass, layer, volume)` for SOLID og CUTOUT. Test verdenskoordinatene til seksjonens boks mot lysvolumet, også bak kameraet. I API v1.1 binder `draw` selv Minecrafts `Globals`-uniform og vertex-, indeks- og seksjonsbufferne. Adapteren kan kalle `draw` allerede i første bilde med et aktivt skyggepass. Chloride håndterer klargjøringen av seksjonsdata. Returverdien er antall tegnede seksjoner, som kan være null hvis ingen opplastet seksjon treffer volumet. `api.visibility()` beskriver kamerabildet og egner seg ikke til å velge skyggekastere.
- Registrer én `addFormatListener` per klientsesjon. Ved formatendring eller fullført ressursreload må adapteren forkaste gamle programvarianter, hente formatet på nytt og bygge terreng- og skyggeprogrammer på rendertråden. Ved kompileringsfeil fjernes kroken og pakkemenyen viser årsaken. Behold vaniljetegning ved feil. Unngå dobbel erstatning gjennom Lightshades generelle pipeline-mixin.

## Akseptanse i Lightshade

Start med Chloride alene som renderer, deretter støttet Sodium alene og til slutt uten backend. Verifiser valg av adapter, fravær av manglende backendklasser og retur fra menyen. Kjør Daylight og Aurora med klassisk transparens og OIT. Kontroller innfasing, animerte cutout-blader og en skyggekaster bak kameraet. Kall skyggetegning i første bilde etter aktivering, og kontroller tegning når seksjoner er lastet opp. Gjenta med formatbytte, ressursreload, deaktivering og dimensjonsbytte. Rapporter shaderkompileringsfeil, manglende teksturbindinger og synlige avvik per pakke og pass.
