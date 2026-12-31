package de.crysxd.pocketknife.feature.pro

import de.crysxd.pocketknife.TestFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppConfigTest {
    private val http = FakeHttp()
    private val dir = TestFiles.newDir()
    private var now = 1_800_000_000_000L

    private fun repo(cacheDir: String = dir) = AppConfigRepository(http = http, cacheDir = cacheDir, clock = { now }, ioDispatcher = Dispatchers.Unconfined)

    private fun file(monthly: String = "m2", extra: String = "") = """
        {"version":1,$extra
         "purchase":{"android":{"monthly":"$monthly","yearly":"y2","lifetime":"l2"},"ios":{"trial":"t2","monthly":"$monthly","yearly":"y2","lifetime":"l2"}}}
    """.trimIndent()

    @Test
    fun `AC24 bundled default has the agreed product ids`() {
        val config = AppConfig.bundled()
        assertTrue(config.isUsable())
        assertEquals("pro_monthly", config.purchase.android["monthly"])
        assertEquals("pro_yearly", config.purchase.ios["yearly"])
        assertEquals("pro_lifetime", config.purchase.android["lifetime"])
        assertEquals("pro_trial_3d", config.purchase.ios["trial"])
        assertNull(config.purchase.android["trial"])
        assertEquals(listOf(ConfigPlan.Trial, ConfigPlan.Monthly, ConfigPlan.Yearly, ConfigPlan.Lifetime), config.planOrder())
        assertEquals("popular", config.tagOf(ConfigPlan.Yearly, now))
        assertEquals("best_value", config.tagOf(ConfigPlan.Lifetime, now))
        assertEquals(ConfigPlan.Yearly, config.planOf(StoreKind.GooglePlay, "pro_yearly"))
        assertEquals(ConfigPlan.Trial, config.planOf(StoreKind.AppStore, "pro_trial_3d"))
    }

    @Test
    fun `AC24 starts with the bundled copy and fetches a fresh file`() = runTest {
        val repo = repo()
        assertEquals("pro_monthly", repo.config.value.purchase.android["monthly"])
        http.body = file()
        assertTrue(repo.refreshIfStale())
        assertEquals(listOf(APP_CONFIG_URL), http.gets)
        assertEquals("m2", repo.config.value.purchase.android["monthly"])
        // a new start reads the cached copy first
        assertEquals("m2", repo().config.value.purchase.android["monthly"])
    }

    @Test
    fun `AC24 a copy younger than 24 hours is not fetched again and an older one is`() = runTest {
        val repo = repo()
        http.body = file()
        repo.refreshIfStale()
        now += 23 * HOUR
        assertFalse(repo.refreshIfStale())
        assertEquals(1, http.gets.size)
        now += 2 * HOUR
        http.body = file(monthly = "m3")
        assertTrue(repo.refreshIfStale())
        assertEquals(2, http.gets.size)
        assertEquals("m3", repo.config.value.purchase.android["monthly"])
    }

    @Test
    fun `AC24 offline keeps the bundled copy and the cached copy`() = runTest {
        val repo = repo()
        http.failure = RuntimeException("offline")
        assertFalse(repo.refreshIfStale())
        assertEquals("pro_monthly", repo.config.value.purchase.android["monthly"])
        // still stale: the next start tries again
        assertTrue(repo.isStale())
        http.failure = null
        http.body = file()
        repo.refreshIfStale()
        http.failure = RuntimeException("offline")
        now += 2 * DAY
        assertFalse(repo.refreshIfStale())
        assertEquals("m2", repo.config.value.purchase.android["monthly"])
    }

    @Test
    fun `AC24 invalid JSON falls back`() = runTest {
        val repo = repo()
        http.body = "<html>not json</html>"
        assertFalse(repo.refreshIfStale())
        assertEquals("pro_monthly", repo.config.value.purchase.android["monthly"])
        assertEquals("pro_monthly", repo().config.value.purchase.android["monthly"])
    }

    @Test
    fun `AC24 an unknown newer version or a file without plans never removes the paywall`() = runTest {
        val repo = repo()
        http.body = """{"version":99,"purchase":{}}"""
        assertFalse(repo.refreshIfStale())
        http.body = """{"version":1,"purchase":{"android":{"monthly":"only"}}}"""
        assertFalse(repo.refreshIfStale())
        assertTrue(repo.config.value.isUsable())
        assertEquals("pro_yearly", repo.config.value.purchase.android["yearly"])
    }

    @Test
    fun `AC24 unknown fields and unknown plans are ignored`() = runTest {
        val repo = repo()
        http.body = file(
            extra = """"features":{"newThing":true},"somethingElse":[1,2,3],""",
        ).replace("\"lifetime\":\"l2\"}", "\"lifetime\":\"l2\",\"weekly\":\"w\"}")
        assertTrue(repo.refreshIfStale())
        val config = repo.config.value
        assertEquals(listOf("m2", "y2", "l2", "w"), config.purchase.android.values.toList())
        assertEquals(listOf("m2", "y2", "l2"), config.productIds(StoreKind.GooglePlay))
        assertEquals(listOf("t2", "m2", "y2", "l2"), config.productIds(StoreKind.AppStore))
        assertNull(config.planOf(StoreKind.GooglePlay, "w"))
    }

    @Test
    fun `AC24 a clock that went back counts as stale`() = runTest {
        val repo = repo()
        http.body = file()
        repo.refreshIfStale()
        now -= 3 * DAY
        assertTrue(repo.isStale())
    }

    @Test
    fun `AC24 a running sale replaces the product and tag and an ended one does not`() {
        val config = AppConfig.parse(
            """{"version":1,"purchase":{"android":{"monthly":"m","yearly":"y","lifetime":"l"},"ios":{"monthly":"m","yearly":"y","lifetime":"l"},
            "sale":{"plan":"yearly","android":"y_sale","ios":"y_sale_ios","endsAt":"2026-12-31T23:59:59Z"}}}""",
        ).getOrThrow()
        val during = 1_790_000_000_000L // 2026-09
        val after = 1_800_000_000_000L // 2027-01
        assertEquals("y_sale", config.productIdOf(StoreKind.GooglePlay, ConfigPlan.Yearly, during))
        assertEquals("y_sale_ios", config.productIdOf(StoreKind.AppStore, ConfigPlan.Yearly, during))
        assertEquals("sale", config.tagOf(ConfigPlan.Yearly, during))
        assertEquals("y", config.productIdOf(StoreKind.GooglePlay, ConfigPlan.Yearly, after))
        assertNull(config.tagOf(ConfigPlan.Yearly, after))
        assertEquals(ConfigPlan.Yearly, config.planOf(StoreKind.GooglePlay, "y_sale"))
        assertEquals("m", config.productIdOf(StoreKind.GooglePlay, ConfigPlan.Monthly, during))
    }
}
