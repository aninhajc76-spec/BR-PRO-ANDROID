"""Espelho em Python das regras puras de ParityLogic.kt.

Serve para validar a especificacao aqui (sem Java/Kotlin neste ambiente);
os mesmos casos estao em player/src/test/.../ParityLogicTest.kt para rodar
no Gradle/GitHub. Nao prova reproducao no aparelho.
"""
import unittest
from datetime import datetime, timezone


def live_extension(fmt, item_ext):
    if fmt != "auto":
        return fmt
    cleaned = "".join(c for c in (item_ext or "") if c.isalnum()).lower()
    return cleaned or "ts"


def resolve_language(saved, device):
    if saved and saved[:2] in ("pt", "en", "es"):
        return saved[:2]
    for candidate in device:
        code = candidate.lower().replace("_", "-")[:2]
        if code in ("pt", "en", "es"):
            return code
    return "en"


def days_between(now_ms, expiry_ms):
    def start(ms):
        d = datetime.fromtimestamp(ms / 1000, tz=timezone.utc)
        return datetime(d.year, d.month, d.day, tzinfo=timezone.utc).timestamp()
    return round((start(expiry_ms) - start(now_ms)) / 86400)


def warn(days):
    return days <= 3


def epg_now(starts, ends, now):
    for i, start in enumerate(starts):
        if start is not None and now >= start and (ends[i] is None or now < ends[i]):
            return i
    nxt = next((i for i, s in enumerate(starts) if s is not None and s > now), None)
    return nxt if nxt is not None else len(starts) - 1


def scrub(start, direction, steps, duration):
    return max(0, min(duration or 10**18, start + direction * 10_000 * max(1, steps)))


class ParityLogicMirror(unittest.TestCase):
    def test_format(self):
        self.assertEqual("ts", live_extension("auto", "ts"))
        self.assertEqual("m3u8", live_extension("m3u8", "ts"))
        self.assertEqual("mpeg", live_extension("mpeg", "ts"))
        self.assertEqual("ts", live_extension("auto", None))

    def test_language(self):
        self.assertEqual("es", resolve_language("es", ["pt-BR"]))
        self.assertEqual("pt", resolve_language(None, ["pt-BR"]))
        self.assertEqual("en", resolve_language(None, ["fr-FR"]))
        self.assertEqual("en", resolve_language(None, []))

    def test_expiry_warning_window(self):
        expiry = datetime(2026, 12, 20, 15, tzinfo=timezone.utc).timestamp() * 1000
        for day, expected_warn in [(10, False), (17, True), (19, True), (20, True), (21, True)]:
            now = datetime(2026, 12, day, 15, tzinfo=timezone.utc).timestamp() * 1000
            self.assertEqual(expected_warn, warn(days_between(now, expiry)), day)

    def test_epg_now(self):
        self.assertEqual(1, epg_now([100, 200, 300], [200, 300, 400], 250))
        self.assertEqual(0, epg_now([100, 200], [200, 300], 50))
        self.assertEqual(1, epg_now([100, 200], [200, 300], 999))

    def test_scrub(self):
        self.assertEqual(90_000, scrub(60_000, 1, 3, 600_000))
        self.assertEqual(0, scrub(10_000, -1, 5, 600_000))
        self.assertEqual(600_000, scrub(590_000, 1, 5, 600_000))

    def test_next_episode_window(self):
        show = lambda pos, dur: 0 < dur - pos <= 60_000
        self.assertTrue(show(540_000, 600_000))
        self.assertFalse(show(500_000, 600_000))
        self.assertFalse(show(600_000, 600_000))


if __name__ == "__main__":
    unittest.main(verbosity=2)
