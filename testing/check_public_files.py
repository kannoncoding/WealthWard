"""Reject unexpected Git-visible files before publishing this foundation.

Run from any directory: python testing/check_public_files.py
This is a file-boundary check; a human must still review content and diffs.
"""
from pathlib import Path
import hashlib
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
ALLOWED = set("""
app/src/test/java/io/github/kannoncoding/wealthward/ui/MovementMethodsTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/MovementMethods.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/BalanceVerificationUiTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/BalanceVerification.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/DeleteAccountAction.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/ExpensePaymentReview.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/GuidedMovementProducts.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/PlanFlowRows.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/SavingGoalEditor.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/SummaryDetails.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/AccountOrder.kt
app/src/main/res/drawable-xxhdpi/ic_account_order_drag_dark.png
app/src/main/res/drawable-xxhdpi/ic_account_order_drag_light.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_autorizar_retencion.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_compra_acredito.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_conversion_crc_usd.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_pagar_tarjeta.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_registrar_gasto.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_registrar_ingreso.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_retirar_efectivo.png
app/src/main/res/drawable-xxhdpi/ic_ww_movement_transferir.png
app/src/main/java/io/github/kannoncoding/wealthward/ui/Calculator.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CalculatorImage.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CreditPurchaseRecurringLink.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/CalculatorUiTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CalculatorData.kt
app/src/test/java/io/github/kannoncoding/wealthward/ui/CalculatorTest.kt
app/src/main/res/drawable/ic_calculator_back.xml
app/src/main/res/drawable/ic_calculator_calc.xml
app/src/main/res/drawable/ic_calculator_entry_next.xml
app/src/main/res/drawable/ic_calculator_gold.xml
app/src/main/res/drawable/ic_calculator_moon.xml
app/src/main/res/drawable/ic_calculator_next.xml
app/src/main/res/drawable/ic_calculator_sun.xml
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/AccountMonthUiTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/CategoryCatalog.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/Categories.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CategoryField.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CalendarDateField.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/CategoryCatalogTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/Appearance.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/ColorThemes.kt
app/src/test/java/io/github/kannoncoding/wealthward/ui/ColorThemesTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/AccountMonth.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/CompactActions.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/LanguageSettings.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/EnglishCatalog.kt
app/src/main/res/drawable-nodpi/cat_launch_art.png
app/src/main/res/drawable-nodpi/wealthward_logo.png
app/src/main/res/drawable-nodpi/wealthward_launcher_art.png
app/src/main/res/mipmap-anydpi/ic_wealthward_launcher.xml
app/src/main/res/mipmap-anydpi-v26/ic_wealthward_launcher.xml
app/src/main/res/drawable/ic_notification_dollar.xml
app/src/main/res/drawable/ic_account_month_receipt.xml
app/src/main/res/drawable/ic_account_month_arrows.xml
app/src/main/res/values-v31/themes.xml
app/src/main/res/font/inter_variable.ttf
app/src/main/res/raw/inter_license.txt
app/src/main/res/font/playfair_display_variable.ttf
app/src/main/res/raw/playfair_display_license.txt
app/src/test/java/io/github/kannoncoding/wealthward/ui/AccountMonthTest.kt
docs/monthly-rollover.md
app/src/main/java/io/github/kannoncoding/wealthward/data/F10Repository.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F10Summary.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F10Screens.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F10PersistenceTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/F07UiTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F07Screens.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F07Forms.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/F07.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F07Schedule.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F07Restore.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F07Repository.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F07Codec.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F07PersistenceTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F07Savings.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/ReserveFunds.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/F08UiTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F08PersistenceTest.kt
app/src/test/java/io/github/kannoncoding/wealthward/domain/F08ProjectionTest.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F08Screens.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/F08.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F08Repository.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/F06.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F06Repository.kt
app/src/test/java/io/github/kannoncoding/wealthward/domain/F06PlanningTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F06PersistenceTest.kt
.github/workflows/android.yml
.gitignore
README.md
app/build.gradle.kts
app/schemas/io.github.kannoncoding.wealthward.data.WealthDatabase/1.json
app/schemas/io.github.kannoncoding.wealthward.data.WealthDatabase/2.json
app/schemas/io.github.kannoncoding.wealthward.data.WealthDatabase/3.json
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/MigrationTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/PersistenceTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F05PersistenceTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/data/F05MigrationTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/F05UiTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/F06UiTest.kt
app/src/androidTest/java/io/github/kannoncoding/wealthward/ui/F06ReminderTest.kt
app/src/main/AndroidManifest.xml
app/src/main/java/io/github/kannoncoding/wealthward/MainActivity.kt
app/src/main/java/io/github/kannoncoding/wealthward/WealthWardApplication.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/FinanceRepository.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/F05Repository.kt
app/src/main/java/io/github/kannoncoding/wealthward/data/WealthDatabase.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/Finance.kt
app/src/main/java/io/github/kannoncoding/wealthward/domain/F05.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/MonthlySummary.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/NextPeriodScreen.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/FullCardPaymentScreen.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/WealthWardApp.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F05Forms.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F05Import.kt
app/src/main/java/io/github/kannoncoding/wealthward/ui/F06Screens.kt
app/src/main/java/io/github/kannoncoding/wealthward/notifications/LocalReminders.kt
app/src/main/res/values/themes.xml
app/src/main/res/drawable/ic_wealthward.xml
app/src/main/res/xml/data_extraction_rules.xml
app/src/test/java/io/github/kannoncoding/wealthward/domain/MoneyTest.kt
app/src/test/java/io/github/kannoncoding/wealthward/domain/F05MoneyTest.kt
app/src/test/java/io/github/kannoncoding/wealthward/ui/ImportTextTest.kt
build.gradle.kts
gradle.properties
gradle/libs.versions.toml
gradle/wrapper/gradle-wrapper.jar
gradle/wrapper/gradle-wrapper.properties
gradlew
gradlew.bat
settings.gradle.kts
testing/check_public_files.py
""".split())
BINARY_SHA256 = {
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_autorizar_retencion.png": "8b599193d456ca128f0720d975439e22c18cb708de278d5efa5d8c4a80c18bbc",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_compra_acredito.png": "f52ec499773e23de2773b36ec56d37b31ce5a35d75e48ed223593d79502186b9",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_conversion_crc_usd.png": "5bba851c6de77aa4abb910a42ea0ac56b074edc8e4aee1b7cc79217efda4b4b4",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_pagar_tarjeta.png": "460a7e1f2528093cff8d8f325032391e31b6a2d3009dcdfe7390d9684e14d033",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_registrar_gasto.png": "246153680075866836b1ce69673e5a282d1cd51bbbfda7213f3d55ed85abe894",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_registrar_ingreso.png": "e8a471dab5eb63b74b80a4728b88f2c46b2fea8e75b4eeed53bbe9b54b236aba",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_retirar_efectivo.png": "4d4d6f94a4d9c88eba1e1683c4a188cc6d02ecaa32bd08f1d6b3a94faed5e161",
    "app/src/main/res/drawable-xxhdpi/ic_ww_movement_transferir.png": "d9e01c16eb9a978053fea567f3c8ee0f11fa798f1bfe78674808f6927bfb32f0",
    "app/src/main/res/drawable-xxhdpi/ic_account_order_drag_dark.png": "85bb535e05b8642844cb0ef0172cb47d1fd7b20c80df97ebab45e105af2b4d77",
    "app/src/main/res/drawable-xxhdpi/ic_account_order_drag_light.png": "13cdb6d330f91e11e932f8ae66317ce0b0b418ae7122edaa8f51f5af00587c27",
    "app/src/main/res/drawable-nodpi/wealthward_launcher_art.png":
        "a8f9d1ea2608c85b7fc82c3b944bdf4ba39dd6be2fe608d89751bcbb9dede027",
    "app/src/main/res/drawable-nodpi/cat_launch_art.png":
        "89e9cfcaad8cfb0b1e1fa4b6c12bc6892735e9d421dbb5464ebd1f44177b3a2f",
    "app/src/main/res/drawable-nodpi/wealthward_logo.png":
        "19f73e7a59543148c9e04b0090465f20e53150835570f8bc89d970fc56e97f90",
    "app/src/main/res/font/inter_variable.ttf":
        "4989b125924991b90d05b2d16e0e388c48f7d5bb8b30539bbf9c755278d0ccaf",
    "app/src/main/res/font/playfair_display_variable.ttf":
        "c40f2293766a503bc70cce9e512ef844a4ccb7cbcde792fe2ea31d191917d8d6",
    "gradle/wrapper/gradle-wrapper.jar":
        "497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7",
}


def main():
    result = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
        cwd=ROOT, check=True, capture_output=True,
    )
    paths = set(result.stdout.decode("utf-8").rstrip("\0").split("\0")) - {""}
    errors = [f"Unexpected public path: {name}" for name in sorted(paths - ALLOWED)]
    for name in sorted(paths & ALLOWED):
        path = ROOT / name
        if path.is_symlink() or not path.is_file():
            errors.append(f"Expected a regular file: {name}")
            continue
        data = path.read_bytes()
        if name in BINARY_SHA256:
            if hashlib.sha256(data).hexdigest() != BINARY_SHA256[name]:
                errors.append(f"Binary checksum mismatch: {name}")
        else:
            try:
                decoded = data.decode("utf-8")
                if "\0" in decoded:
                    errors.append(f"Binary content in text file: {name}")
            except UnicodeDecodeError:
                errors.append(f"Invalid UTF-8 text: {name}")
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"PASS: {len(paths)} public paths match the reviewed allowlist and binary checksums.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
