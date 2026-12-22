package com.micmax.ascolta

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {
    private val json = """
        {"tag_name":"v1.4.0-b1020","name":"Ascolta 1.4.0 (build 1020)","body":"Novità",
         "assets":[{"name":"notes.txt","browser_download_url":"https://github.com/micmax1000-afk/Ascolta/releases/download/v1.4.0-b1020/notes.txt","size":10},
                   {"name":"ascolta.apk","browser_download_url":"https://github.com/micmax1000-afk/Ascolta/releases/download/v1.4.0-b1020/ascolta.apk","size":8765432}]}
    """.trimIndent()

    @Test fun urlApkSoloHttpsGitHub() {
        assertTrue(UpdateLogic.isAllowedDownloadUrl("https://github.com/owner/repo/releases/download/v1/ascolta.apk"))
        assertTrue(UpdateLogic.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/file.apk"))
        assertFalse(UpdateLogic.isAllowedDownloadUrl("http://github.com/file.apk"))
        assertFalse(UpdateLogic.isAllowedDownloadUrl("https://github.com.evil.example/file.apk"))
        assertFalse(UpdateLogic.isAllowedDownloadUrl("https://example.com/file.apk"))
        assertFalse(UpdateLogic.isAllowedDownloadUrl(null))
    }

    @Test fun numeroDiBuildDalTag() {
        assertEquals(1020, UpdateLogic.codeFromTag("v1.4.0-b1020"))
        assertEquals(1019, UpdateLogic.codeFromTag(" v1.3.0-b1019 "))
        assertNull(UpdateLogic.codeFromTag("v1.4.0"))
        assertNull(UpdateLogic.codeFromTag("v1.4.0-beta"))
    }

    @Test fun leggeLaRelease() {
        val r = UpdateLogic.parseRelease(json)!!
        assertEquals(1020, r.code)
        assertEquals("v1.4.0-b1020", r.tag)
        assertEquals("Ascolta 1.4.0 (build 1020)", r.name)
        assertEquals("https://github.com/micmax1000-afk/Ascolta/releases/download/v1.4.0-b1020/ascolta.apk", r.apkUrl)
        assertEquals(8765432L, r.size)
        assertEquals("Novità", r.notes)
    }

    @Test fun senzaApkONumeroNonCeAggiornamento() {
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1-b5","assets":[]}"""))
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1","assets":[{"name":"a.apk","browser_download_url":"u"}]}"""))
        assertNull(UpdateLogic.parseRelease("non è json"))
    }

    @Test fun confrontoVersioni() {
        val r = UpdateLogic.parseRelease(json)
        assertTrue(UpdateLogic.isNewer(r, 1019))
        assertFalse(UpdateLogic.isNewer(r, 1020))
        assertFalse(UpdateLogic.isNewer(r, 2000))
        assertFalse(UpdateLogic.isNewer(null, 1))
    }

    @Test fun sceglieLaBuildPiuNuova() {
        val list = """[
          {"tag_name":"v1.3.0-b1019","prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v1/ascolta.apk"}]},
          {"tag_name":"v1.4.0-b1020","prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v2/ascolta.apk"}]}
        ]"""
        assertEquals(1020, UpdateLogic.pickBest(list)!!.code)
        assertNull(UpdateLogic.pickBest("[]"))
        assertNull(UpdateLogic.pickBest("non è json"))
    }

    @Test fun leVersioniProvaNonSiPropongonoMai() {
        // prerelease «prova» più nuova della stabile: si propone la stabile
        val list = """[
          {"tag_name":"v1.5.0-prova-b1100","prerelease":true,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v1/ascolta.apk"}]},
          {"tag_name":"v1.4.0-b1020","prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v2/ascolta.apk"}]}
        ]"""
        assertEquals(1020, UpdateLogic.pickBest(list)!!.code)
        // anche se per errore non fosse marcata prerelease, il tag «prova» basta a escluderla
        val soloProva = """[
          {"tag_name":"v1.5.0-prova-b1100","prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v1/ascolta.apk"}]}
        ]"""
        assertNull(UpdateLogic.pickBest(soloProva))
        assertTrue(UpdateLogic.isProva("v1.5.0-prova-b1100"))
        assertFalse(UpdateLogic.isProva("v1.4.0-b1020"))
    }

    @Test fun bozzeEPrereleaseEscluse() {
        val list = """[
          {"tag_name":"v1.6.0-b1200","draft":true,"prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v1/ascolta.apk"}]},
          {"tag_name":"v1.5.0-b1100","draft":false,"prerelease":true,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v2/ascolta.apk"}]},
          {"tag_name":"v1.4.0-b1020","draft":false,"prerelease":false,"assets":[{"name":"ascolta.apk","browser_download_url":"https://github.com/owner/repo/releases/download/v3/ascolta.apk"}]}
        ]"""
        assertEquals(1020, UpdateLogic.pickBest(list)!!.code)
    }
}
