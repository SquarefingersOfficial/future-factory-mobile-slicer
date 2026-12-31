"""Build-time single-key lookup in Orca's order: defaults, parent chain, includes (list order), own keys.
Not a full flattener (that is the Kotlin Flattener)."""

_MISSING = object()


class Flattener:
    def __init__(self, defaults):
        self.defaults = defaults  # kind -> {key: default string}

    def get(self, rec, key, default=_MISSING):
        v = self._lookup(rec, key)
        if v is not _MISSING:
            return v
        d = self.defaults.get(rec.kind, {}).get(key, _MISSING)
        if d is not _MISSING:
            return d
        if default is _MISSING:
            raise KeyError(key)
        return default

    def _lookup(self, rec, key):
        while rec is not None:
            if key in rec.data:
                return rec.data[key]
            for inc in reversed(rec.includes):
                if key in inc.data:
                    return inc.data[key]
            rec = rec.parent
        return _MISSING


def as_list(v):
    """Vector keys are JSON lists in presets but one string in defaults; both give a list of strings."""
    if isinstance(v, list):
        return [str(x) for x in v]
    if v is None or v == "":
        return []
    return [str(v)]
