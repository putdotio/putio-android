import java.io.File
import org.gradle.api.GradleException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NodeToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun resolvesValidPosixToolExecutable() {
        val root = createFixture()
        val executable = NodeTools.requireToolExecutable(
            nodeModulesDir = root.resolve("node_modules"),
            packageJson = root.resolve("package.json"),
            pnpmLock = root.resolve("pnpm-lock.yaml"),
            packageName = "@google/design.md",
            binName = "designmd",
            isWindows = false,
        )
        assertEquals(root.resolve("node_modules/.bin/designmd"), executable)
    }

    @Test
    fun resolvesWindowsCmdToolExecutable() {
        val root = createFixture(windows = true)
        val executable = NodeTools.requireToolExecutable(
            nodeModulesDir = root.resolve("node_modules"),
            packageJson = root.resolve("package.json"),
            pnpmLock = root.resolve("pnpm-lock.yaml"),
            packageName = "oxfmt",
            binName = "oxfmt",
            isWindows = true,
        )
        assertEquals(root.resolve("node_modules/.bin/oxfmt.cmd"), executable)
    }

    @Test
    fun stripsPeerSuffixFromLockfileVersion() {
        val root = createFixture(lockedDesignMdVersion = "1.2.3(zod@4.5.6)")
        val executable = NodeTools.requireToolExecutable(
            nodeModulesDir = root.resolve("node_modules"),
            packageJson = root.resolve("package.json"),
            pnpmLock = root.resolve("pnpm-lock.yaml"),
            packageName = "@google/design.md",
            binName = "designmd",
            isWindows = false,
        )
        assertEquals(root.resolve("node_modules/.bin/designmd"), executable)
    }

    @Test
    fun rejectsMissingNodeModulesDirectory() {
        val root = createFixture(createNodeModules = false)
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("not installed in node_modules (found none)"))
        assertTrue(error.message.orEmpty().contains("run pnpm install --frozen-lockfile"))
    }

    @Test
    fun rejectsMissingModulesYamlStamp() {
        val root = createFixture(createModulesStamp = false)
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("not installed in node_modules (found none)"))
    }

    @Test
    fun rejectsStaleInstalledPackageVersion() {
        val root = createFixture(installedOxfmtVersion = "7.8.8")
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("oxfmt 7.8.9 is not installed in node_modules (found 7.8.8)"))
    }

    @Test
    fun rejectsLockfileMismatchAgainstPackageJson() {
        val root = createFixture(lockedOxfmtVersion = "7.8.8")
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("pnpm-lock.yaml has oxfmt 7.8.8, expected 7.8.9"))
    }

    @Test
    fun rejectsMissingDevDependency() {
        val root = createFixture(includeOxfmtInPackageJson = false)
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("package.json must pin oxfmt in devDependencies"))
    }

    @Test
    fun rejectsMissingBinExecutable() {
        val root = createFixture(createBinFiles = false)
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "@google/design.md",
                binName = "designmd",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("executable designmd is missing or not executable in node_modules/.bin"))
        assertTrue(error.message.orEmpty().contains("run pnpm install --frozen-lockfile"))
    }

    @Test
    fun rejectsNonExecutablePosixBin() {
        val root = createFixture(binExecutable = false)
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("executable oxfmt is missing or not executable in node_modules/.bin"))
    }

    @Test
    fun rejectsLockfileSpecifierMismatchAgainstPackageJson() {
        val root = createFixture(lockedOxfmtSpecifier = "^7.8.9")
        val error = assertThrows(GradleException::class.java) {
            NodeTools.requireToolExecutable(
                nodeModulesDir = root.resolve("node_modules"),
                packageJson = root.resolve("package.json"),
                pnpmLock = root.resolve("pnpm-lock.yaml"),
                packageName = "oxfmt",
                binName = "oxfmt",
                isWindows = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("pnpm-lock.yaml has oxfmt specifier ^7.8.9, expected 7.8.9"))
    }

    private fun createFixture(
        windows: Boolean = false,
        createNodeModules: Boolean = true,
        createModulesStamp: Boolean = true,
        createBinFiles: Boolean = true,
        binExecutable: Boolean = true,
        includeOxfmtInPackageJson: Boolean = true,
        lockedDesignMdVersion: String = "1.2.3",
        lockedOxfmtSpecifier: String = "7.8.9",
        lockedOxfmtVersion: String = "7.8.9",
        installedOxfmtVersion: String = "7.8.9",
    ): File {
        val root = temp.newFolder()
        val devDeps = buildString {
            append("""    "@google/design.md": "1.2.3"""")
            if (includeOxfmtInPackageJson) {
                append(",\n    \"oxfmt\": \"7.8.9\"")
            }
        }
        root.resolve("package.json").writeText(
            """
            {
              "private": true,
              "packageManager": "pnpm@9.8.7",
              "devDependencies": {
            $devDeps
              }
            }
            """.trimIndent(),
        )
        root.resolve("pnpm-lock.yaml").writeText(
            """
            ---
            lockfileVersion: '9.0'

            importers:

              .:
                configDependencies: {}
                packageManagerDependencies:
                  pnpm:
                    specifier: 9.8.7
                    version: 9.8.7
            ---
            lockfileVersion: '9.0'

            settings:
              autoInstallPeers: true
              excludeLinksFromLockfile: false

            importers:

              .:
                devDependencies:
                  '@google/design.md':
                    specifier: 1.2.3
                    version: $lockedDesignMdVersion
                  oxfmt:
                    specifier: $lockedOxfmtSpecifier
                    version: $lockedOxfmtVersion
            """.trimIndent(),
        )
        if (createNodeModules) {
            val nodeModules = root.resolve("node_modules").apply { mkdirs() }
            if (createModulesStamp) {
                nodeModules.resolve(".modules.yaml").writeText("storeDir: /tmp/store\n")
            }
            nodeModules.resolve("@google/design.md").apply { mkdirs() }
                .resolve("package.json").writeText("""{"version":"1.2.3"}""")
            nodeModules.resolve("oxfmt").apply { mkdirs() }
                .resolve("package.json").writeText("""{"version":"$installedOxfmtVersion"}""")
            if (createBinFiles) {
                val bin = nodeModules.resolve(".bin").apply { mkdirs() }
                val suffix = if (windows) ".cmd" else ""
                bin.resolve("designmd$suffix").apply {
                    writeText("bin")
                    if (!windows) setExecutable(binExecutable)
                }
                bin.resolve("oxfmt$suffix").apply {
                    writeText("bin")
                    if (!windows) setExecutable(binExecutable)
                }
            }
        }
        return root
    }
}
