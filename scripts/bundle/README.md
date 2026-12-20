# Packaging next

Stage the native payload from CI's two native artifacts:

```bash
bash scripts/bundle/stage-native.sh candidate
```

Inputs default to `target/native/histmersion` and `target/native/histmersion-server`. To stage downloaded artifacts:

```bash
bash scripts/bundle/stage-native.sh candidate target/downloaded-native
```

The script prints the new directory, `target/bundle/candidate`. It refuses an existing stage, unsafe names,
symlinked staging directories and missing/nonexecutable inputs. It copies bytes without building or running them.
It also stages the retained launcher/relink scripts, LICENSE/NOTICE and tracked seed assets; local extracts,
builders and test fixtures do not ship.

This is M11 S1's payload stage. It is not yet a complete installable bundle: kit, Maven repository, PostgreSQL,
converter and generated third-party notices are the later slices in [the M11 plan](../../rewrite/m11/plan.md).
The copied helper scripts' next-specific execution remains part of those slices.

Run the isolated tests on the stock Bash and Python:

```bash
/bin/bash -n scripts/bundle/stage-native.sh
python3 -m unittest discover -s scripts/bundle/tests -p 'test_stage_native.py' -v
```

Do not run the retained `server.sh` to build next. It still invokes master's removed task names and starts local
native builds. Native images are built only by CI's `native` job; record their evidence as **CI-proved** with the
job and artifact identity. No staging, installer test or smoke run may touch the live install or its data.
