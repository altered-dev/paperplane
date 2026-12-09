# Paperplane

- Follow the module boundaries in the README. If the local `docs/` directory is present, consult `docs/architecture.md` for ownership, DI, and navigation, and `docs/refactor.md` for migration status.
- Use the pinned `./kotlin` wrapper and YAML module definitions. Run host tests after each ownership change. Before changing Android packaging, compare the new APK against the reference APK and verify update compatibility.
- Run `python3 scripts/check-module-graph.py` after changing module dependencies.
- Keep each class responsible for one operation, state, or lifetime. Give it a name that says what it does or owns. Use a function for a simple transformation. Document the observed failure, the reason for the workaround, and the condition for removing it beside the affected code.
- Use the [Compose API guidelines](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-api-guidelines.md) and [component API guidelines](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-component-api-guidelines.md). Reuse the [design system](common/ui/README.md) and preserve focus, touch, accessibility, and reduced motion.
