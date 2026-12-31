package io.github.mangi.eta.agent.terminal

import android.content.Context
import android.os.Build
import io.github.mangi.eta.agent.terminal.linux.RootlessLinuxInstaller
import io.github.mangi.eta.agent.terminal.linux.VerifiedArtifact
import io.github.mangi.eta.agent.terminal.linux.VerifiedArtifactDownloader
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

internal object CodexCliInstaller {
    const val VERSION = "0.177.4"
    private const val INSTALL_DIRECTORY = "opt/eta/codex"
    private const val ENTRY = "usr/local/bin/codex"

    suspend fun install(
        context: Context,
        terminal: TerminalExecutionContext,
        progress: (CodingInstallProgress) -> Unit,
        log: (String) -> Unit,
    ) {
        val asset = Build.SUPPORTED_ABIS.firstNotNullOfOrNull(::assetFor)
            ?: error("Codex 暂不支持此设备的 CPU 架构。")
        val root = File(checkNotNull(terminal.linuxRootfsPath))
        val installs = File(root, INSTALL_DIRECTORY)
        val entry = File(root, ENTRY)
        check(installs.mkdirs() || installs.isDirectory) { "无法创建 Codex 安装目录。" }
        check(entry.parentFile!!.mkdirs() || entry.parentFile!!.isDirectory) { "无法创建 CLI 启动目录。" }
        val oldInstall = managedRelease(root)
        val archive = File.createTempFile("eta-codex-", ".tgz", context.cacheDir)
        try {
            val staging = Files.createTempDirectory(installs.toPath(), "release-").toFile()
            installRelease(terminal, root, staging, archive, entry, oldInstall, asset, progress, log)
        } finally {
            archive.delete()
        }
    }

    private suspend fun installRelease(
        terminal: TerminalExecutionContext,
        root: File,
        staging: File,
        archive: File,
        entry: File,
        oldInstall: File?,
        asset: Asset,
        progress: (CodingInstallProgress) -> Unit,
        log: (String) -> Unit,
    ) {
        val temporaryLink = File(entry.parentFile, ".eta-codex-${staging.name}").toPath()
        var activated = false
        try {
            log("正在下载 Codex $VERSION 的 ${asset.arch} Linux 安装包。")
            check(VerifiedArtifactDownloader().download(asset.artifact, archive) { bytes, total ->
                progress(CodingInstallProgress("正在下载 Codex", bytes, total))
            }) { "Codex 下载失败或校验不通过，请检查网络后重试。" }
            progress(CodingInstallProgress("正在解压 Codex"))
            RootlessLinuxInstaller.extract(archive, staging, xz = false, stripComponents = 1)
            progress(CodingInstallProgress("正在验证 Codex"))
            val candidate = File(staging, asset.binary)
            check(candidate.isFile && candidate.canExecute()) { "Codex 安装包缺少可执行文件。" }
            val target = root.toPath().relativize(candidate.toPath())
            val result = CodingAgentInstaller.execute(terminal, "${shellQuote("/$target")} --version", 20, onOutput = log)
            check(result.exitCode == 0 && "codex-cli $VERSION" in result.output) { "Codex 在当前 PRoot 环境启动失败，请查看安装日志。" }
            coroutineContext.ensureActive()
            Files.createSymbolicLink(temporaryLink, entry.parentFile!!.toPath().relativize(candidate.toPath()))
            Files.move(temporaryLink, entry.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            activated = true
            oldInstall?.deleteRecursively()
        } finally {
            if (!activated) staging.deleteRecursively()
            Files.deleteIfExists(temporaryLink)
        }
    }

    fun removeManaged(terminal: TerminalExecutionContext) {
        val root = File(checkNotNull(terminal.linuxRootfsPath))
        val release = managedRelease(root) ?: return
        Files.deleteIfExists(File(root, ENTRY).toPath())
        check(release.deleteRecursively()) { "无法清理 Codex 安装目录。" }
    }

    private fun managedRelease(root: File): File? {
        val entry = File(root, ENTRY).toPath()
        if (!Files.isSymbolicLink(entry)) return null
        val installs = File(root, INSTALL_DIRECTORY).toPath()
        val target = entry.parent.resolve(Files.readSymbolicLink(entry)).normalize()
        if (!target.startsWith(installs) || target.nameCount != installs.nameCount + 5) return null
        val local = installs.relativize(target)
        if (!local.getName(0).toString().startsWith("release-") ||
            local.getName(1).toString() != "vendor" ||
            local.getName(3).toString() != "bin" || local.fileName.toString() != "codex"
        ) return null
        val release = installs.resolve(local.getName(0))
        return release.toFile().takeIf { Files.isDirectory(release, NOFOLLOW_LINKS) }
    }

    private data class Asset(val arch: String, val binary: String, val artifact: VerifiedArtifact)

    private fun assetFor(abi: String): Asset? {
        val arch: String
        val triple: String
        val size: Long
        val sha256: String
        when (abi) {
            "arm64-v8a" -> {
                arch = "arm64"
                triple = "aarch64-unknown-linux-musl"
                size = 158_903_045
                sha256 = "bdc7e9f5645badfaac5af26f147e7c885bab95e98662c4d4d49fccffb0f90b1c"
            }
            "x86_64" -> {
                arch = "x64"
                triple = "x86_64-unknown-linux-musl"
                size = 156_572_468
                sha256 = "59e1a39c26fefa79dc757aaaa0bdcb5416d68b0cb27f0f810b63f653c3709182"
            }
            else -> return null
        }
        val fileName = "codex-$VERSION-linux-$arch.tgz"
        return Asset(
            arch,
            "vendor/$triple/bin/codex",
            VerifiedArtifact(
                id = "codex-linux-$arch",
                version = VERSION,
                fileName = fileName,
                url = "https://registry.npmjs.org/@openai/codex/-/$fileName",
                sha256 = sha256,
                sizeBytes = size,
                fallbackUrls = listOf("https://registry.npmmirror.com/@openai/codex/-/$fileName"),
            ),
        )
    }
}
