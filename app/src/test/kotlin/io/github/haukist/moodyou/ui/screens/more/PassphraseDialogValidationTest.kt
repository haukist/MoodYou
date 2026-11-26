package io.github.haukist.moodyou.ui.screens.more

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassphraseDialogValidationTest {

  @Test
  fun confirmEnabled_respectsPurposeLengthBlankAndUpdatingState() {
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.NONE, "valid123", false))

    // Restore allows any non-empty input regardless of length or updating state
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.RESTORE_ENCRYPTED, "", false))
    assertTrue(isPassphraseDialogConfirmEnabled(PassphrasePurpose.RESTORE_ENCRYPTED, "a", true))
    assertTrue(isPassphraseDialogConfirmEnabled(PassphrasePurpose.RESTORE_ENCRYPTED, " ", false))

    // Export setup requires policy length >= 8 and non-blank
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.EXPORT_ENCRYPTED, "abcdefg", false))
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.EXPORT_ENCRYPTED, "        ", false))
    assertTrue(isPassphraseDialogConfirmEnabled(PassphrasePurpose.EXPORT_ENCRYPTED, "abcdefgh", true))

    // Auto-backup setup additionally disables confirm while an encryption update is in flight
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.AUTO_BACKUP_ENCRYPT, "abcdefg", false))
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.AUTO_BACKUP_ENCRYPT, "        ", false))
    assertFalse(isPassphraseDialogConfirmEnabled(PassphrasePurpose.AUTO_BACKUP_ENCRYPT, "abcdefgh", true))
    assertTrue(isPassphraseDialogConfirmEnabled(PassphrasePurpose.AUTO_BACKUP_ENCRYPT, "abcdefgh", false))
  }
}
