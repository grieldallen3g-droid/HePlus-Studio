# Updating the He+ engine

1. Back up the current `app/src/main/python/hep_v10.py`.
2. Replace it with the new, versioned He+ interpreter.
3. Run `python -m unittest discover -s tests -v` from the project root.
4. Confirm the engine version and update `CHANGELOG.md`.
5. Build a new APK through GitHub Actions.
6. Install and test the APK before distributing it.

Keep the bridge API (`run_source(source, working_directory)`) stable where possible. This keeps the Android UI independent of interpreter implementation details.
