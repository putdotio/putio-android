package io.putdotio.android.playback

import io.putdotio.android.OpenSourceNotice

private const val MAVEN_CENTRAL = "https://repo1.maven.org/maven2"
private const val FFMPEG_DECODER = "https://github.com/putdotio/media3-ffmpeg-decoder"
private val FFMPEG_DECODER_TAG = "v${BuildConfig.FFMPEG_DECODER_VERSION}"
private val FFMPEG_DECODER_NOTICE = "$FFMPEG_DECODER/blob/$FFMPEG_DECODER_TAG/NOTICE"
private val FFMPEG_DECODER_MAVEN = "io/put/media3-ffmpeg-decoder/${BuildConfig.FFMPEG_DECODER_VERSION}"
private const val FONTCONFIG_COMMIT_LENGTH = 8
private const val ASS_MEDIA = "https://github.com/peerless2012/libass-android"
private const val FREETYPE = "https://gitlab.freedesktop.org/freetype/freetype/-"
private val FREETYPE_TAG = "VER-${BuildConfig.FREETYPE_VERSION.replace('.', '-')}"
private const val HARFBUZZ = "https://github.com/harfbuzz/harfbuzz"
private const val FONTCONFIG = "https://gitlab.freedesktop.org/fontconfig/fontconfig/-"
private const val LIBUNIBREAK = "https://github.com/adah1972/libunibreak"
private val LIBUNIBREAK_TAG = "libunibreak_${BuildConfig.LIBUNIBREAK_VERSION.replace('.', '_')}"
private const val EXPAT = "https://github.com/libexpat/libexpat"
private val EXPAT_TAG = "R_${BuildConfig.EXPAT_VERSION.replace('.', '_')}"

public val playbackNotices: List<OpenSourceNotice> = listOf(
    OpenSourceNotice(
        name = "media3-ffmpeg-decoder",
        version = BuildConfig.FFMPEG_DECODER_VERSION,
        license = "Apache-2.0",
        copyright = "Copyright © put.io and The Android Open Source Project",
        sourceUrl = "$FFMPEG_DECODER/tree/$FFMPEG_DECODER_TAG",
        licenseUrl = "$FFMPEG_DECODER/blob/$FFMPEG_DECODER_TAG/LICENSE",
    ),
    OpenSourceNotice(
        name = "FFmpeg",
        version = BuildConfig.FFMPEG_VERSION,
        license = "LGPL-2.1-or-later",
        copyright = "Copyright © 2000-2026 the FFmpeg developers. " +
            "This software is based in part on the work of the Independent JPEG Group.",
        sourceUrl = "$MAVEN_CENTRAL/$FFMPEG_DECODER_MAVEN/" +
            "media3-ffmpeg-decoder-${BuildConfig.FFMPEG_DECODER_VERSION}-ffmpeg-source.tar.xz",
        licenseUrl = "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html",
    ),
    OpenSourceNotice(
        name = "FFmpeg third-party notices",
        version = BuildConfig.FFMPEG_VERSION,
        license = "Zlib, MIT, ISC, IJG, BSL-1.0, BSD-3-Clause",
        copyright = "Copyright notices of the third-party code compiled into FFmpeg",
        sourceUrl = FFMPEG_DECODER_NOTICE,
        licenseUrl = FFMPEG_DECODER_NOTICE,
    ),
    OpenSourceNotice(
        name = "ass-media",
        version = BuildConfig.ASS_MEDIA_VERSION,
        license = "MIT",
        copyright = "Copyright © 2025 peerless2012",
        sourceUrl = "$ASS_MEDIA/tree/v${BuildConfig.ASS_MEDIA_VERSION}",
        licenseUrl = "$ASS_MEDIA/blob/v${BuildConfig.ASS_MEDIA_VERSION}/LICENSE",
    ),
    OpenSourceNotice(
        name = "libass",
        version = BuildConfig.LIBASS_VERSION,
        license = "ISC",
        copyright = "Copyright © 2006-2016 libass contributors",
        sourceUrl = "https://github.com/libass/libass/tree/${BuildConfig.LIBASS_VERSION}",
        licenseUrl = "https://github.com/libass/libass/blob/${BuildConfig.LIBASS_VERSION}/COPYING",
    ),
    OpenSourceNotice(
        name = "FreeType",
        version = BuildConfig.FREETYPE_VERSION,
        license = "FTL",
        copyright = "Portions of this software are copyright © The FreeType Project (www.freetype.org). " +
            "All rights reserved.",
        sourceUrl = "$FREETYPE/tree/$FREETYPE_TAG",
        licenseUrl = "$FREETYPE/blob/$FREETYPE_TAG/docs/FTL.TXT",
    ),
    OpenSourceNotice(
        name = "FriBidi",
        version = BuildConfig.FRIBIDI_VERSION,
        license = "LGPL-2.1-or-later",
        copyright = "Copyright © the FriBidi authors",
        sourceUrl = "$ASS_MEDIA/tree/v${BuildConfig.ASS_MEDIA_VERSION}",
        licenseUrl = "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html",
    ),
    OpenSourceNotice(
        name = "HarfBuzz",
        version = BuildConfig.HARFBUZZ_VERSION,
        license = "MIT",
        copyright = "Copyright © the HarfBuzz authors",
        sourceUrl = "$HARFBUZZ/tree/${BuildConfig.HARFBUZZ_VERSION}",
        licenseUrl = "$HARFBUZZ/blob/${BuildConfig.HARFBUZZ_VERSION}/COPYING",
    ),
    OpenSourceNotice(
        name = "fontconfig",
        version = BuildConfig.FONTCONFIG_COMMIT.take(FONTCONFIG_COMMIT_LENGTH),
        license = "HPND-sell-variant",
        copyright = "Copyright © 2000-2007 Keith Packard and the fontconfig authors",
        sourceUrl = "$FONTCONFIG/tree/${BuildConfig.FONTCONFIG_COMMIT}",
        licenseUrl = "$FONTCONFIG/blob/${BuildConfig.FONTCONFIG_COMMIT}/COPYING",
    ),
    OpenSourceNotice(
        name = "libunibreak",
        version = BuildConfig.LIBUNIBREAK_VERSION,
        license = "Zlib",
        copyright = "Copyright © Wu Yongwei, Tom Hacohen, Petr Filipsky, Andreas Röver",
        sourceUrl = "$LIBUNIBREAK/tree/$LIBUNIBREAK_TAG",
        licenseUrl = "$LIBUNIBREAK/blob/$LIBUNIBREAK_TAG/LICENCE",
    ),
    OpenSourceNotice(
        name = "Expat",
        version = BuildConfig.EXPAT_VERSION,
        license = "MIT",
        copyright = "Copyright © 1998-2000 Thai Open Source Software Center Ltd and Clark Cooper; " +
            "© 2001-2025 Expat maintainers",
        sourceUrl = "$EXPAT/tree/$EXPAT_TAG",
        licenseUrl = "$EXPAT/blob/$EXPAT_TAG/expat/COPYING",
    ),
)
