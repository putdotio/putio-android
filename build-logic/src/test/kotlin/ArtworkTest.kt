import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ArtworkTest {
    @Test
    fun distributionRequiresAnExplicitStoreIdentity() {
        for (selection in listOf(null, "", "blueprint", "nightly")) {
            assertThrows(IllegalArgumentException::class.java) {
                Artwork.select("productionRelease", selection, distribution = true)
            }
        }
        assertEquals(Artwork.CHARCOAL, Artwork.select("productionRelease", "charcoal", true))
        assertEquals(Artwork.CHARCOAL, Artwork.select("productionRelease", "production", true))
        assertEquals(Artwork.STARFIELD, Artwork.select("productionRelease", "starfield", true))
    }

    @Test
    fun localVariantsNeverInheritAStoreOverride() {
        for (variant in listOf("nightlyDebug", "nightlyRelease", "productionDebug")) {
            assertEquals(Artwork.BLUEPRINT, Artwork.select(variant, "starfield", true))
        }
    }
}
