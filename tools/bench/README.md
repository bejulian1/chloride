# Chloride benchmark harness

The harness behind the benchmark reports in `docs/04`–`docs/06`. `bench/` is a small Fabric mod (`chloridebench`)
that creates a seeded world, flies or turns the camera along fixed paths, times every frame around
`Minecraft.runTick` and writes JSON lines to `out/`. The shell scripts start one fresh game per run on a private
Xvfb display with Vulkan, sound muted; the Python scripts turn `out/` into the report tables.

It was built for one reference machine (Linux, NVIDIA RTX 2080, Vulkan) and is research tooling, not a polished
product. Copy the folder somewhere with space (a world is ~150 MB), then:

```bash
export JAVA_HOME=/path/to/jdk-25
export SODIUM_JAR=/path/to/sodium-fabric-0.9.3-beta.1+mc26.3.jar   # only for the `sodium` config
mkdir -p jars && cp ../../build/libs/chloride-0.1.0+26.3.jar jars/chloride-f2.jar
./run3.sh prepare -Pb_sceneA=3184,100,4368      # once: world + scenes (seed 2080263), ~5 min
./run3.sh bench chloride b1 full                 # one run; configs: vanilla | sodium | chloride[-variant][-zgc][-stack]
./run3.sh bench sodium b1 full
python3 f25.py                                    # tables from out/
```

Environment variables:

| Variable | Default | Meaning |
| --- | --- | --- |
| `JAVA_HOME` | required | JDK 25 |
| `SODIUM_JAR` | `jars/sodium-fabric-0.9.3-beta.1+mc26.3.jar` | Sodium jar for the `sodium` config |
| `TESTKO` | `./noqueue.sh` (run directly) | A queue script (`<agent> <label> -- <command...>`) to serialise Minecraft runs on a shared machine |
| `BENCH_DIR` | this folder | Working copy used by `go.sh`, `batch.sh` and `post*.sh` |
| `BENCH_W`, `BENCH_H` | `1920`, `1080` | Window size (the game starts at this size and is never resized) |

`jars/stack/*.jar` are extra mods for the `-stack` variants. The scripts expect the NVIDIA Vulkan ICD at
`/usr/share/vulkan/icd.d/nvidia_icd.json`; edit `run3.sh` for other GPUs. See the method chapters of `docs/02` and
`docs/06` for what each pass measures and how noise from other processes is detected.
