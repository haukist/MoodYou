package io.github.haukist.moodyou.data.local

import io.github.haukist.moodyou.data.local.DefaultSeedData.SeedAction
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultSeedDataTest {

  @Test
  fun resolveSeedAction_classifiesNullUpgradeNoneAndInvalidVersions() {
    assertEquals(SeedAction.Initial, DefaultSeedData.resolveSeedAction(null))
    assertEquals(SeedAction.Initial, DefaultSeedData.resolveSeedAction(""))
    assertEquals(SeedAction.Initial, DefaultSeedData.resolveSeedAction("   "))

    assertEquals(SeedAction.Upgrade(0), DefaultSeedData.resolveSeedAction("0"))
    assertEquals(SeedAction.Upgrade(-1), DefaultSeedData.resolveSeedAction("-1"))

    // Corrupt/unparseable markers safely resolve to None to prevent default resurrection
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction("invalid"))
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction(DefaultSeedData.CURRENT_SEED_VERSION))
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction(" 1 "))
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction("2"))
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction("${Int.MAX_VALUE}"))
  }

  @Test
  fun metadataConstants_haveExpectedStableValues() {
    assertEquals("initial_seed_version", DefaultSeedData.KEY_INITIAL_SEED_VERSION)
    assertEquals("1", DefaultSeedData.CURRENT_SEED_VERSION)
    assertEquals(SeedAction.None, DefaultSeedData.resolveSeedAction(DefaultSeedData.CURRENT_SEED_VERSION))
  }
}
