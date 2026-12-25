import unittest

from label_prs import LABELS, labels_for, labels_set_by_hand, plan_changes

CORE = "game-app/game-core/src/main/java/games/strategy"
CORE_TEST = "game-app/game-core/src/test/java/games/strategy"
HEADED = "game-app/game-headed/src/main/java/games/strategy"


class LabelsForTest(unittest.TestCase):
    def test_ai_fix_with_a_test(self):
        files = {
            f"{CORE}/triplea/ai/pro/ProCombatMoveAi.java": 60,
            f"{CORE_TEST}/triplea/ai/pro/ProCombatMoveAiTest.java": 90,
        }
        self.assertEqual(
            {"AI", "Fix", "M"}, labels_for("fix(ai): count landed units once", files)
        )

    def test_type_needs_no_structured_title(self):
        files = {f"{HEADED}/triplea/ui/BottomBar.java": 5}
        self.assertEqual({"UI", "Fix", "S"}, labels_for("Fix buttons being clipped", files))

    def test_no_type_when_the_title_does_not_tell(self):
        files = {f"{HEADED}/triplea/ui/MapPanel.java": 5}
        self.assertEqual({"UI", "S"}, labels_for("Smooth map scrolling", files))

    def test_word_that_only_starts_like_a_type_is_not_one(self):
        files = {f"{HEADED}/triplea/ui/MapPanel.java": 5}
        self.assertEqual({"UI", "S"}, labels_for("Fixture placement on small maps", files))

    def test_title_prefix_may_be_capitalized_or_end_in_a_slash(self):
        files = {f"{CORE}/engine/data/GameData.java": 5}
        self.assertEqual({"Feature", "S"}, labels_for("Feat: Add a rule", files))
        self.assertEqual({"Feature", "S"}, labels_for("feat/launch menu", files))
        self.assertEqual({"Feature", "S"}, labels_for("feat (rules): add a rule", files))

    def test_fix_that_only_touches_the_build_is_internal(self):
        files = {".github/workflows/verify.yml": 5, "gradle/libs.versions.toml": 2}
        self.assertEqual({"Build", "Internal"}, labels_for("fix(build): print failures", files))

    def test_installer_change_reaches_players_so_the_title_decides(self):
        files = {"game-app/game-headed/build.install4j": 4}
        self.assertEqual({"Fix"}, labels_for("fix(mac): pass the zoom option", files))

    def test_only_tests(self):
        files = {f"{CORE_TEST}/triplea/ai/pro/ProPurchaseAiTest.java": 300}
        self.assertEqual({"Tests only", "Internal"}, labels_for("Seed the random choices", files))

    def test_sweeping_change_gets_no_area(self):
        files = {
            f"{CORE}/triplea/ai/pro/ProAi.java": 1,
            f"{CORE}/triplea/odds/calculator/BattleCalculator.java": 1,
            f"{CORE}/triplea/delegate/MoveDelegate.java": 1,
            f"{CORE}/engine/history/History.java": 1,
            f"{HEADED}/triplea/ui/MapPanel.java": 1,
        }
        self.assertEqual({"Internal", "S"}, labels_for("refactor: rename a method", files))

    def test_size_counts_production_java_only(self):
        files = {
            f"{CORE}/engine/data/GameData.java": 50,
            f"{CORE_TEST}/engine/data/GameDataTest.java": 900,
            "docs/development/README.md": 900,
        }
        self.assertEqual({"Fix", "S", "Docs"}, labels_for("fix: load old saves", files))

    def test_size_boundaries(self):
        file = f"{CORE}/engine/data/GameData.java"
        test = f"{CORE_TEST}/engine/data/GameDataTest.java"
        self.assertEqual({"M"}, labels_for("Tidy", {file: 51, test: 1}))
        self.assertEqual({"M"}, labels_for("Tidy", {file: 250, test: 1}))
        self.assertEqual({"L"}, labels_for("Tidy", {file: 251, test: 1}))

    def test_flags_more_than_50_untested_lines(self):
        file = f"{CORE}/engine/data/GameData.java"
        self.assertEqual({"S"}, labels_for("Tidy", {file: 50}))
        self.assertEqual({"M", "No Tests"}, labels_for("Tidy", {file: 51}))


class PlanChangesTest(unittest.TestCase):
    def test_replaces_automatic_labels_that_no_longer_apply(self):
        add, remove = plan_changes({"UI", "M"}, {"UI", "S", "No Tests"}, set())
        self.assertEqual(({"M"}, {"S", "No Tests"}), (add, remove))

    def test_leaves_other_labels_alone(self):
        _, remove = plan_changes({"UI"}, {"Highlight", "dependencies"}, set())
        self.assertEqual(set(), remove)

    def test_type_chosen_by_hand_replaces_the_automatic_one(self):
        add, remove = plan_changes({"Internal"}, {"Internal", "Feature"}, {"Feature"})
        self.assertEqual((set(), {"Internal"}), (add, remove))

    def test_type_removed_by_hand_does_not_block_another(self):
        add, _ = plan_changes({"Feature"}, set(), {"Fix"})
        self.assertEqual({"Feature"}, add)

    def test_label_removed_by_hand_stays_off(self):
        add, _ = plan_changes({"UI", "No Tests"}, {"UI"}, {"No Tests"})
        self.assertEqual(set(), add)


class LabelsSetByHandTest(unittest.TestCase):
    def test_last_event_of_each_label_decides(self):
        events = [("UI", "github-actions"), ("UI", "DanVanAtta"), ("Maps", "github-actions")]
        self.assertEqual({"UI"}, labels_set_by_hand(events))


class LabelsTest(unittest.TestCase):
    def test_descriptions_fit_the_100_characters_github_allows(self):
        too_long = [name for name, (_, text) in LABELS.items() if len(text) > 100]
        self.assertEqual([], too_long)


if __name__ == "__main__":
    unittest.main()
