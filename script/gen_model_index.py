#!/usr/bin/env python3
"""Write src/main/resources/assets/eln/model/index.txt: every OBJ model path under assets/eln/model (relative to it).
Obj3DFolder reads it to load all models (scanning the mod jar is not possible under the 26.x module system).
The code-CAD ones are read from build/generated/cad: run `./gradlew generateCadModels` first. Re-run after adding or removing
models (ModelIndexTest)."""
import os
top = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
root = os.path.join(top, 'src', 'main', 'resources', 'assets', 'eln', 'model')
cad = os.path.join(top, 'build', 'generated', 'cad', 'assets', 'eln', 'model')
if not os.path.isdir(cad): raise SystemExit(cad + ' is missing: run ./gradlew generateCadModels first')
paths = sorted({os.path.relpath(os.path.join(d, f), r).replace(os.sep, '/')
                for r in (root, cad) for d, _, fs in os.walk(r) for f in fs if f.lower().endswith('.obj')})
open(os.path.join(root, 'index.txt'), 'w').write('\n'.join(paths) + '\n')
print(len(paths), 'models')
