#!/usr/bin/env python3
from pathlib import Path

import yaml


ROOT = Path(__file__).resolve().parents[1]
ALLOWED = {
    "app": {"feature", "common", "contracts"},
    "feature": {"common", "contracts"},
    "common": {"common"},
    "contracts": set(),
}
APP_PRODUCTS = {"app", "app/airplay-only"}
APP_SHELL = "app/shell"
AIRPLAY_ONLY = "app/airplay-only"
FILE_AND_KEYBOARD = {"feature/files", "feature/keyboard"}


def read_yaml(path):
    with path.open(encoding="utf-8") as file:
        return yaml.safe_load(file)


def dependency_coordinates(path):
    settings = read_yaml(path)
    for template in settings.get("apply", []):
        template_path = ROOT / template[2:] if template.startswith("//") else path.parent / template
        yield from dependency_coordinates(template_path)
    for section, entries in settings.items():
        if section.split("@", 1)[0] not in {"dependencies", "test-dependencies"}:
            continue
        for entry in entries:
            yield entry if isinstance(entry, str) else next(iter(entry))


def project_dependencies(module, coordinates):
    for coordinate in coordinates:
        if coordinate.startswith("//"):
            yield (ROOT / coordinate[2:]).resolve().relative_to(ROOT).as_posix()
        elif coordinate.startswith("."):
            yield (ROOT / module / coordinate).resolve().relative_to(ROOT).as_posix()


def check_graph():
    modules = read_yaml(ROOT / "project.yaml")["modules"]
    errors = []
    if len({Path(module).name for module in modules}) != len(modules):
        errors.append("Kotlin Toolchain module basenames must be unique")
    coordinates = {module: list(dependency_coordinates(ROOT / module / "module.yaml")) for module in modules}
    graph = {module: set(project_dependencies(module, entries)) for module, entries in coordinates.items()}
    for module, dependencies in graph.items():
        group = module.split("/", 1)[0]
        if group not in ALLOWED or (group == "app" and module not in APP_PRODUCTS | {APP_SHELL}):
            errors.append(f"Unexpected module {module}")
            continue

        pending = list(dependencies)
        visited = set()
        while pending:
            target = pending.pop()
            if target in visited:
                continue
            visited.add(target)
            if target not in graph:
                errors.append(f"{module} references undeclared module {target}")
                continue
            if target == module:
                errors.append(f"Dependency cycle through {module}")
            shared_app_module = module in APP_PRODUCTS and target == APP_SHELL
            if target.split("/", 1)[0] not in ALLOWED[group] and not shared_app_module:
                errors.append(f"{module} cannot reach {target}")
            pending.extend(graph[target])
        if module == AIRPLAY_ONLY:
            for target in visited & FILE_AND_KEYBOARD:
                errors.append(f"{module} must not reach {target}")
            for target in ({module} | visited) & coordinates.keys():
                if any(entry.startswith("io.ktor:ktor-server-") for entry in coordinates[target]):
                    errors.append(f"{module} reaches Ktor Server through {target}")

    if errors:
        raise SystemExit("\n".join(sorted(set(errors))))
    print(f"Module graph passed ({len(graph)} modules)")


if __name__ == "__main__":
    check_graph()
