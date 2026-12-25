package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFastProvidersTest {

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        VidVaultProvider.resetForTest()
        FMoviesProvider.resetForTest()
        VegaPlayProvider.resetForTest()
    }

    @Test
    fun freekzGeneratesTokenAndSelectsOriginalPlusHindiDub() {
        val tok = FreekzProvider.generateClientToken(1700000000L)
        assertTrue(tok.startsWith("1700000000,"))
        assertEquals(32, tok.substringAfter(',').length)

        val candidates = listOf(
            FreekzProvider.SubjectCandidate("101", "Avengers: Endgame", "avengers-endgame", 1, "2019-04-26", "", true),
            FreekzProvider.SubjectCandidate("102", "Avengers: Endgame [Hindi]", "avengers-endgame-hin", 1, "2019-04-26", "Hindi Dub", true),
            FreekzProvider.SubjectCandidate("103", "Avengers: Infinity War", "infinity-war", 1, "2018-04-27", "", true)
        )
        val picked = FreekzProvider.selectBestCandidates(candidates, "Avengers: Endgame", "2019", isTv = false, season = 1)
        assertEquals(listOf("101", "102"), picked.map { it.subjectId })
    }

    @Test
    fun bingrParsesEdgeHlsAndSubtitles() {
        val json = """
            {
              "provider": {"id": "orbit", "label": "Edge"},
              "streams": [
                {
                  "url": "https://api.rousav.tech/p/abc/master.m3u8",
                  "type": "hls",
                  "quality": "4K 2160p",
                  "language": "hi",
                  "subtitles": [{"url": "https://subs.example/hi.vtt", "label": "Hindi"}]
                }
              ]
            }
        """.trimIndent()
        val streams = BingrProvider.parseDecodedPayload(json, "https://bingr.st", "Jawan")
        assertEquals(1, streams.size)
        assertEquals("bingr", streams[0].providerId)
        assertEquals("4K", streams[0].qualityBadge)
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertEquals("https://bingr.st/", streams[0].headers["Referer"])
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun sevenMoviesParsesCinezoMultiAudioHlsAndDirect() {
        val json = """
            {
              "quality": {"resolution": "2160p"},
              "audio": [{"language": "hi"}, {"language": "en"}],
              "stream": {
                "hls": "https://media.punkflix.net/s/abc/index.m3u8",
                "direct": "https://cdn.punkflix.net/movie.mkv"
              },
              "subtitles": [{"url": "https://subs.punkflix.net/en.vtt", "language": "en", "title": "English"}]
            }
        """.trimIndent()
        val streams = SevenMoviesProvider.parseCinezoPayload(json, "Avengers: Endgame")
        assertEquals(2, streams.size)
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertEquals(StreamMediaType.PROGRESSIVE, streams[1].mediaType)
        assertEquals(MimeTypes.VIDEO_MATROSKA, streams[1].mimeType)
        assertTrue(streams[0].isMultiAudio)
        assertEquals("4K", streams[0].qualityBadge)
    }

    @Test
    fun arrowTvParsesVidCineDashAndQualities() {
        val dashJson = """
            {
              "source": {
                "url": "https://proxy.yenime.net/manifest.mpd?id=1",
                "type": "dash",
                "label": "Zendaya",
                "defaultQuality": "720p"
              }
            }
        """.trimIndent()
        val dash = ArrowTvProvider.parseSourceJson(dashJson, "Zendaya", "Avengers: Endgame")
        assertEquals(1, dash.size)
        assertEquals(StreamMediaType.DASH, dash[0].mediaType)
        assertEquals(MimeTypes.APPLICATION_MPD, dash[0].mimeType)
        assertEquals("720p", dash[0].qualityBadge)
    }

    @Test
    fun dahmerMoviesParsesMovieAndSeriesStremioPayloads() {
        val stremioJson = """
            {
              "streams": [
                {"url": "https://cdn.111477.xyz/strem/Stranger.Things.S01E01.2160p.REMUX.mkv", "title": "1080p BluRay • 3.9 GB"},
                {"url": "https://cdn.111477.xyz/bad/archive.zip", "title": "Archive"}
              ]
            }
        """.trimIndent()
        val streams = DahmerTvProvider.parseStremioResponse(stremioJson, "Stranger Things")
        assertEquals(1, streams.size)
        assertEquals("dahmer_tv", streams[0].providerId)
        assertEquals("4K", streams[0].qualityBadge)
    }

    @Test
    fun castleDerivesKeyAndMatchesMovieOrSeries() {
        val key = CastleProvider.deriveAesKey("MTIzNDU2Nzg5MA==")
        assertEquals(16, key.size)
        assertEquals("1234567890T!BgJB", String(key, Charsets.UTF_8))

        val env = com.google.gson.JsonParser.parseString(
            """
            {
              "data": {
                "rows": [
                  {"id": "111", "title": "Stranger Things", "movieType": "1"},
                  {"id": "222", "title": "Avengers: Endgame", "movieType": "2"}
                ]
              }
            }
            """.trimIndent()
        ).asJsonObject
        assertEquals("222", CastleProvider.pickBestSearchMatchId(env, "Avengers: Endgame", "2019", isTv = false))
        assertEquals("111", CastleProvider.pickBestSearchMatchId(env, "Stranger Things", "2016", isTv = true))
    }

    @Test
    fun cinejoySealsRequestsAndParsesStreamsAndCaptions() {
        val (sealed, session) = CinejoyProvider.sealGateRequest("""{"path":"/Light/movie"}""".toByteArray())
        assertTrue(sealed.size > 79)
        assertEquals(2, sealed[0].toInt())
        assertEquals(2, sealed[1].toInt())
        assertEquals(32, session.responseKey.size)

        val envelope = """
            {
              "status": 200,
              "data": {
                "stream": [
                  {
                    "type": "hls",
                    "playlist": "https://lightspeed.st/hls/test/master.m3u8",
                    "captions": [
                      {"url": "https://subs.wing.st/en.vtt", "language": "English", "type": "vtt"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val streams = CinejoyProvider.parseGateStreamEnvelope(
            jsonText = envelope,
            laneName = "Light",
            isFourK = true,
            title = "Avengers: Endgame",
            siteOrigin = "https://cinejoy.pk"
        )
        assertEquals(1, streams.size)
        assertEquals("cinejoy", streams[0].providerId)
        assertEquals("Cinejoy Light", streams[0].serverName)
        assertEquals("4K", streams[0].qualityBadge)
        assertEquals("https://cinejoy.pk", streams[0].headers["Origin"])
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun movyParsesDecryptedSourcesAndMultiAudio() {
        val sampleSeed = "59925869.IIZtXDXGyaeT02jn1LRBhC"
        val sampleCipher = "7j6fP-AQahc2_kYGhRr0oYATYIKiLTlmRhc4AbVWf4nv-H9qld9oroP3yMS8GBn5A94WdagblkMo9MO1RDbOr7KLCDNgKPwcpzV_CzTcDxP9YoYtapLkU_3cmNWTyp4NtzlpZnPtRsMmFEOBhMmrGobmRmr8b8HwVXWAA5GG5xXfnX2bqDVe_-zNMXfwWgKK8n-3ZT1YqzeazKB9dtUnos87VapZWfY6uuEf4CG4ZroKWYBN7fTBYF37_mdgZnzn7dIlyCpZ2s3WFnFgKCZiLmdAtT_lJ3Iha6fm0of1B4RQWaFS8uG8VTID1qIwTDC02EUCZsspBYyOsq-r9J5Qo9M1c8UuiBipawcnBNZyeTvMRZgJXCWb8UK_oHC9K10JUZdvde3gMRrkz_pZrATtad9xRMp750ccsDL-7tqPFm-dMpgnW_SlAncmJ_0KtKPyshS7-qnCowx0DZnQgx0BkacKbTBLgWHbMxnfF3UNvk6yBWmngZB7X7FfmsefYzkGN0pmP3IhVE0flDKELD6gL0rRJi6dAB3dL8pVU3_DtpvXRmHLQjPZbmBmQ56y2l1upEpJTEK50bSuXCUpzIBsFFHZ5NKMzC_YWZngZqDws1ZzXPfkK7Cl82dvxUn5OIsrAdq4EkaiCTdp_KO19L9mPLvROb8Pmldo81IJuwT4CCzvYZFsVa5X7afsoSrGQov_VtR6XF4y0zn0s8RUBmjiGhmESSKsRYd7bwg29txMa1EKauhEQWD4AuXr1gHTd5CDDodaRKD7pQ7Ek8sTB6FiY0Z1StEYlatSELPtsi1NoFldnm1t24-RfT5HZcQK8PjF4fthONIyp74OE2mxe8njpvVU8KZwIeAjvsLw3MR4p20kKKNZTLutGsxk6gcaR4uUhvi2gXcaPgY7BpIkUj9DGbyTXG2l4O0hSH-EeGM2iM8ejeeYMCrVtVkxr33241vxu9E8oAZ17tYeAmu7LrPb4g6nfIz2Twd3_-TbNdFCDp9Ol29jVGg2xohtxcOmCaMwL7L1KMr_-mODpc2x_qRSqWkZx0tA3ymT32P3ezGh1KxXNTneb16bBRp8gZ0auIeSLi7BLaYcMfQAqHoc5nnHQUE5D-PGIx187tV8MzwtGRnCs_oOEZ7q2saWsocWhGPDm1DK5U-FQHNmAnUF4svDCcbVBgKCk1JIX3SB3fhyRjBnaf4FiUPeL9rlGxUMJwdnS4VnifTgs_pFCxtSmGLCnjQtTPn6_IxTy91SjCrjWELl1UbG9yzym19l4TN-esZM7iMG3BHJtFZF5VfT5RaDmUla1O-banbWBJzMUE5wTVO_rLMcDSrjib3p6Sfew1NUgzBJZMIo031RdDDMnKaKfcmewHEEjLrNwqVzpbKV4Fk5G84jDJYkZeFzabdhs8p5WwGRLaxRzNWtPl3dUWWZiByqOlgjJDQOELMfgukKWacmFIbHkkF_YzxEY1anRAnpfxXqeoturm1rDyt-E0uvYhDEa2M702U9Lw4wsmqfWk9-IaqU2Q3G0PIA6EIgMpQf65tUQxlhYWxWNY1epXvndPGhHBUOqiOMCH0DTUoSqrltdRgutjsGB9_Rgdhex2AUAyGMef3pzFhXLLdo2EQQq0lHD38-6Imb1ie4yn8Xj7V9kd96-Uc1dYqRNi6sO64q3wvqs_Y5pUxEiMKBCnjkSX4WUuYGzOIQChr_ZyM9Pa7yt6JF2iyFBMny4dqwDd9k40ETBC85eyAvsvewvC7xjTWAHWi-fDkss1QhBs1STAWYXzm7NJkVLVl82etMiRvi3ezDT955-dYzctMVfXiBUd_tSN4vXToEWL113YIELbUwZ6Bmq1PUgnUOd6ZhkjmmRF6foLQS5wdj5k-8HIQqDmFRXalgr20MaHgQ1NrD2Mm5qix8wmA1YXeF8r7NWz8S4KrsbCFT_hzzbfBbkc4XbVbPVwqkmZnaYFnsghjcC8JEaLF7dHcq6u1E2-dftuR_e3XulisKPzO2URa_af1WO3lvnrvC0RtW1EqUcAcBDSjgA8u2xN9Tg85QI08fUsDrgvPRme08zjUEkFqDOxuUQqEDdK1LIc-SMbFWXgdsJFqYxVOFe_TrD90z8xF3oIZuG4rSn1wxVqfWeYVqnqySd86u_2yXxGmpnl9xJ6h_JYf7E9Cy7ZS2LJZ92Veu6VGCYif_oWZf3t6ZWK9E5jhKrwmZF1H3kru0gNUw6NpqTIrnDLnm1B0OHc5xAMpscpyudTdIijFDDxEjdu02EKnaY1k1zZ4kFR0T_5wYIVPhxOQI8rCfBhEsYBDdcYphfZSJZS61Pkxf5P91Gxwkn6JQhM-lBHhxNGL-0y3LSSLNqKXEi83rHcGRKfxZcyrvY0fjeCAlR5NC_vCuwnLNN1vhcLT_Zsr6is7BG2V1TLUwDlFqKx6WnOAEtkTSNhx3Z67SatY0svJ6NFjSz1eiSzhcQ7-zr00wXVP10gYUcttfdsa3PCxnThJCFUcnuzgkAIlC32Djzyij6zklNVevoXOSm_bS4Q5HYLWBIhWnk4ySR0X_imSNVi5uzhwOMWYMBX_yPuNvgBdrWy7maaPq2uB_LmYJMb6rDmjWfl-Qjg5TgsKMUOjeCFO9rhEJlzMnsO4LIidMc66Z921pu9H35md73J4kTXtFST6ZAwVAzlop3DmXRjhx8_ZbDuN5JBcDGXZ9tb3H_2LmXWtLaTuOYU-oxL6TK7Fa6mCcwKKsljwjGxk9TlewkhX2H0U25PAxr60MHAVYtmLI3IybM7lFmEgOvBvUHPLp5ZwNKbkUTKup_po0snZiF_xFPTBM2xJtd0DXLozIMdfiiMTFcM54XpGzCZlyoXMSsF3ImNkvqoo3sRgld7ZUrANQCGtEZ8RL76_7qNA6SFkWOZw89FYKLNxdqyL4eeWNa2QxPqjRUXnkBjWk1a5lz8-0RK1Ctfva27WTaQFkhFK0jj3LfnqrNN3oaGACCMjYEI-U_gKjeox0YXEPwj7vnVZDUUqcmxvj_obBbJVfMbz33Lfu4-qeZp-6dwKZvPIpTBINWEGVx-FtQVSmZ5WaT68t_FKznie8XykRT1UqgZfx2wZ0twDRV-a5z-dvX-p-Q43Wj8EAZ_I_nVD7kx3ihj1m_ZtDtxNsLmubB58p54UQ4iZIeQlluAW5W9InASbBcirDK1dpem-CgqpCHRvY3Wa3GW6W7oJIiIGwd3r6f4UoZ6R2-vV4W_WayY0Entdv3oAnzAgSJP-VNFwyMuYrCPhfyGWEJK8rF4P0-QV1vTLStwNTkxn0n8lsLtW4xqEvFW1kQr_JYhMOcrOYzolPTlgiI_EtYQkC_ZbM-p0EQyN3ghMoIxEPVp7DLaJd7YrJv3tvYjBFu1aGfprSASLNRTuLPHr9a1c6Hz49-ZqyDrMwOo2mROUSaPqIhTHzFv_ZUpKBt-JyRx1h7rIuaFlHyPHanPfft4l6esyh_Nyos9G9iJTgpivyVQXPcFnw2BRJpXZuWs72D64i36TGIfQguDAh1n8yIlsYJ_6BKEquXS65FP_Eud2kyo75x3VBKC8aNqmhWZ8dXIgnXvAvURteFkPBVaqsLRiC8BgLxQ0c-imKn-4d-hyymy1iQxcp8irb-hPcvjXJ-Uzf7h-44yMBS1Hsti4oZqgEO0zx7mzJpwrTVGCL0zInoe3287Re1MSPnEmrfa-3uYEFJFzNZp-3-xkcoHwIuct2Zk6pXSuBOhnvjGUqcosKpqEp-RONBiphE0IBeNZCX8gSRD-egkuJvQA2SaBAqhEXj3UYLEh-kOTCO-Yf6oGZseMChJe_uicwspATFjNORlp4EUXmcjLF7BIdV0yaO_Ukh-gE4DGCgDvZ-VMPqy1ayaYSheiDWHMzRDVrktltAXA6U75g77pjAuzHnaMsXvixP8cRfdrE1r3Mk_nvCaV6gZFxxqAtpsed_NLkpjTFLawdpeGvIzzpOQE7DkXui-ht9BWmjBXByYJZ6GrGPG_U0BCPmx5fcrvJ60c10Dm7cC57PNcgRkODOS7tbV7aHpLrRXxjjhiLaglLa4iS6jFqRQuPlz7XThW1NSi2Wxb5zKB68uJV_9fpl82QOqfBwO6QaMAvjSTekq0NOjae497xSyt4IHA6OlJfJD1a2GByCEPpuA4pXQc73SAKzMyEIYaJbi1vDrv_uWKvP72kjIsIkXDSMRnLVf9YZHjxAzYwOClMGZZiEiTPAGdqrTdPW3DbSEmJ0srElaPIcdp8CC32AL9MB69T_oZ3Ced0P7aLZKRGCeJmQVq81pFPoFnB_LmQKFkZDwj_XtRRR1i7Wa7iJ_pdH1NbEGpo83MS3Btmq2bkqlBS8rSIrqR_KDA1GOi_7WDK0RM7WnzSzjCUGeVNMHZSTNO19JgQHRHM9WZOBcpScosbq24XQtrENqdKGzqLqYTbMCBmREL_CglmWjrFPjIiiqxGQI9AFeavMndG37yRf0U-EPyQF3tYfxVVhq3IueJsuosuHmq_X8qOH7TniTyp_WhTP8W-a41Hyfux4YW8tVycQ6208YDd1k4FyoL0sOpFEOEv05ViLaXhTIB8B6t6PNO_PwWfPI67PJ-ClNC-1rTEKmXe93M-s2x243T1PvTFCYkjIXqz5FS_jYEOBShlsIiHOjB7-ciRAaEnXLWVundxlATpi25zMQd1HtavyMz5yqYuSyIW6LHLOLk7J70AupTJpPmNqgQNs_Dm-BFPqupyoPj5uHindxcXrv4ByyVPD_RW7rfGTFUVA1P6zph-gDr6o8EakOlg81aAvdxyBcIKuBEYg9dbBR76GqDf07FQoweGgw944GuMOMTQD_VhiWEBx2x7TQQRXlEVHcre3drNgUKB8zKMYT9mvQCvAcPpHSLv0xRoWOc84b5qNyyGVwnj-32crMeZOrXRCR-q0D9KxTSOoPwrAT5Fjz29Ojsn9Jo4IVbbe7WG2D_vET7UfBziRAEkoHkJzaxN2EJiZJ2U3rtuNtbVP4-DeOCeUOPC2J7zZhDarOhF2WrIhbBIEuWWaj7BPo6ZxG4nDX5O1qbe0hszGgtsIJ3S0YWMy7JKzcO8kMxodCiEmwadizv7e6EnvUsM0eLeqh-BjtAICGeVolj1LxEPAL6j8DNlb5NHuEcYQuoNidKBeG4N2n5sdMbc8Fm3WniX3bOVsrj2SxujJGE8Cil9rx6LHiQ5akwlM3GF-PSFlW3cdvnE42i1x0GDVyQuOXvsXP21ztReoNkLDJwFmjV2EAYxwfgTusbrjqmL4827L6PvXBiHWlt89GPE57nS8jNdJYqk4P61KzV0OhGHub_-m0n8JdIwAQq9z1eBClBBSAty7Vkc9KghvpQF0Wq9pvqGOTDY8JdlQh4vMvLXmUPsrUimkvH5nVCdZO4ZMLQtOtIZ4N7kfBtYz55CjQFRG3j2X2r6LRsfTnEWIAY3RdzbV3dm7hZgcCWJzdp-6-DWoKjrXkc3G3Pqf1U0D8qEDkNFiUYGyf8QScZK_JpW54b48B0U8A9W7y-hTgFYqwtxNulxSV0NKS4Rnah6TGR4jDQwEmi9mBzYJgOnt-7vI8d4Ptefw_gEKZTGb2Bl2Tka4fPcuUjuCB-ULuGmKZRl36zOZw8paBb1S4ZPFJchkK9EZV6tJqJpZu6QQgHx-ZjnEWDXL4bfpeles9eYB7eiSGvzHX6QKVpIP_jMZWjT_9zR-MAtNAinzd4gRC3JmCOzV1-yVTPrm5qUTDVnvZ1qTrFmTV6VphhFiTmp_mk09Syp1eLyIcYAXpUic1Ko_dg3Gm3W-xbDK9ujuKCUMOxXX1YwvvPNZJ4xG75KteQBJv2ZzvvJ3IuGRgMm1e-A0h7RDU41T8vdvIvq9LQMAxX0xp2hVi-dnsT3hTjPtNoextV5sCGxN-xekKKOGUtBVvbGZY5Z80YWzTrliid4qCmU1MdOwO4obyIdJZEMJizH4HTOc8RvgYhXT9kS7r_5ulkHBbVA5jxGeRTd0Ox93TUQVp9KWujui4Jlybbi5nlXwqSgHr_3Z867D5wvX8kcDeJbcOjDMzJvWxq-jkXW5k6TcEYRw61U4XmCukluxk6QVexkHAfp8acmfzwKzmLcvOjmaTOcA_HwXOjILgPZ6glUw8JXN9MxzEo3Y7D0Ujq3pUM1y3SgS3NYJO4BnyRwTL39xrqyIoTwufM-frRoIsNmGd9I_nQSjuzBa1EkMH9d0of6U2e4bLM8_Zjo0F3tylF-Ds7SwbX0774l0_mbZ_HdXm9zmQk0oQdGTuacOxQc7NzONSOXebJvZWykr0zJddYDS0QjDjy7uC_uggAi8LGx7ZJseex5PpTpZRwPEwDwlTZECWppCssYvKDCLBQ6KtA-j5lNQQiQ_IXNMRcqnnjoAR954lvmAwqG03At182kqa9YeAhP3Ddo0hHQW-fdcEnVfRgPa5-mO8Ijt-WWB_sHCvGA3iGhgUfyDVOEpjzsiC56dDA7UPZzmAGPjPEKZpwt4KD4h3ys7xR_WfXVBjTKhnrDP1pxCgqvpf3H5BIHVgG4HbUxLjJihNjm571lwGsgMghYpmEyrDRQcNsOIrz_BxHD29hqqg1lpw2tXEiS-uARiRYqyZg_CBNZ4aJkp69y"
        val realPlain = MovyProvider.decryptMvm1Payload(sampleCipher, sampleSeed, 299534)
        assertTrue(realPlain.contains("moon.goldenkite.top"))

        val decrypted = """
            {
              "audio": "hindi",
              "sources": [
                {"url": "https://moon.goldenkite.top/vd/test/master.m3u8", "quality": "1080p", "format": "hls"}
              ],
              "subtitles": [
                {"url": "https://cdn.example/hi.srt", "language": "Hindi"}
              ]
            }
        """.trimIndent()
        val streams = MovyProvider.parseDecryptedSources(
            jsonText = decrypted,
            serverName = "Delhi",
            dubbedLang = "hi",
            title = "Avengers: Endgame",
            siteOrigin = "https://www.movy.sx"
        )
        assertEquals(1, streams.size)
        assertEquals("movy", streams[0].providerId)
        assertEquals("Movy Delhi", streams[0].serverName)
        assertEquals("1080p", streams[0].qualityBadge)
        assertTrue(streams[0].audioLanguages.contains("hi"))
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun netOutRewritesEvDomainAndParsesMultiAudioMaster() {
        val rewritten = NetOutProvider.applyEvDomain(
            "https://old.example.com/V2JQg/hls3/01/08531/master.m3u8",
            "https://ev-new.example.org"
        )
        assertEquals("https://ev-new.example.org/V2JQg/hls3/01/08531/master.m3u8", rewritten)

        val epUrl = NetOutProvider.extractWatchoutCandidateUrl(
            """{"1": "https://cdn.example.com/s01e01/master.m3u8", "2": "https://rpmhub.site/#abc"}""",
            isTv = true,
            episode = 1
        )
        assertEquals("https://cdn.example.com/s01e01/master.m3u8", epUrl)
        assertNull(NetOutProvider.extractWatchoutCandidateUrl("""{"2": "https://rpmhub.site/#abc"}""", isTv = true, episode = 2))

        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en"
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080
            1080.m3u8
        """.trimIndent()
        val langs = NetOutProvider.parseAudioLanguagesFromMaster(master)
        assertTrue(langs.contains("hi") && langs.contains("en"))
        assertEquals("1080p", NetOutProvider.parseMaxQualityFromMaster(master))
    }

    @Test
    fun arrowTvBuildsUpdatedBackendUrlsAndParsesPunkflixPayload() {
        assertEquals(
            "https://punkflix.net/movie/27205.json",
            ArrowTvProvider.buildEndpointUrl("jennifer", 27205, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://q.vidgold.vip/tv?id=1399&season=1&episode=2&mode=json&sources=s1",
            ArrowTvProvider.buildEndpointUrl("anne", 1399, isTv = true, season = 1, episode = 2)
        )
        assertEquals(
            "https://proxy.yenime.net/movie?id=27205&mode=json&sources=zendaya&hevc=1",
            ArrowTvProvider.buildEndpointUrl("zendaya", 27205, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://proxy1.flikhub.net/movie?id=27205&mode=json&sources=berlin&hevc=1",
            ArrowTvProvider.buildEndpointUrl("berlin", 27205, isTv = false, season = 1, episode = 1)
        )

        val punkflixJson = """
            {
              "quality": {"resolution": "2160p"},
              "audio": [{"language": "en"}, {"language": "hi"}],
              "stream": {
                "hls": "https://media.punkflix.net/s/abc/index.m3u8"
              },
              "subtitles": [
                {"url": "https://subs.punkflix.net/en.vtt", "language": "en", "title": "English"}
              ]
            }
        """.trimIndent()
        val streams = ArrowTvProvider.parseSourceJson(punkflixJson, "Argon", "Inception")
        assertEquals(1, streams.size)
        assertEquals("arrow_tv", streams[0].providerId)
        assertEquals("4K", streams[0].qualityBadge)
        assertEquals("https://player.vidcine.net/", streams[0].headers["Referer"])
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertTrue(streams[0].isMultiAudio)
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun vidVaultBuildsEndpointsParsesMkvAndExtractsEndToEnd() = runBlocking {
        assertEquals(
            "https://vidvault.to/api/movie/27205",
            VidVaultProvider.buildApiUrl(27205, isTv = false, season = 1, episode = 1, baseUrl = "https://vidvault.to")
        )
        assertEquals(
            "https://vidvault.to/api/tv/66732/1/2",
            VidVaultProvider.buildApiUrl(66732, isTv = true, season = 1, episode = 2, baseUrl = "https://vidvault.to")
        )

        val apiJson = """
            {
              "files": [
                {
                  "country": "US",
                  "size": "1.40 GB",
                  "url": "https://mkv.wt1zl0r2ox.workers.dev/file5/d/low720",
                  "quality": "720p",
                  "language": "English"
                },
                {
                  "country": "US",
                  "size": "3.41 GB",
                  "url": "https://mkv.wt1zl0r2ox.workers.dev/file5/d/hi1080",
                  "quality": "1080p",
                  "language": "Hindi. English."
                }
              ]
            }
        """.trimIndent()
        val parsed = VidVaultProvider.parseApiJson(apiJson, "Inception", "https://vidvault.to")
        assertEquals(2, parsed.size)
        // Highest quality sorted first
        assertEquals("1080p", parsed[0].qualityBadge)
        assertEquals("720p", parsed[1].qualityBadge)
        assertEquals("vidvault", parsed[0].providerId)
        assertEquals("VidVault 1080p (3.41 GB)", parsed[0].serverName)
        assertEquals(MimeTypes.VIDEO_MATROSKA, parsed[0].mimeType)
        assertEquals(StreamMediaType.PROGRESSIVE, parsed[0].mediaType)
        assertTrue(parsed[0].isDirectFile)
        assertTrue(parsed[0].isMultiAudio)

        VidVaultProvider.httpClientOverrideForTest = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(apiJson.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val emitted = mutableListOf<String>()
        val extracted = VidVaultProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it.url) }
        )
        assertEquals(2, extracted.size)
        assertEquals(2, emitted.size)
        assertEquals("https://mkv.wt1zl0r2ox.workers.dev/file5/d/hi1080", extracted.first().url)
    }

    @Test
    fun fMoviesDecryptsVidnestAndVidrockFiltersFakePngAndFallsBackCleanly() = runBlocking {
        fun gcmEncrypt(keyBytes: ByteArray, ivBytes: ByteArray, plaintext: ByteArray): String {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                javax.crypto.Cipher.ENCRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, ivBytes)
            )
            val ct = cipher.doFinal(plaintext)
            return MovieBoxPlayV2Crypto.b64UrlEncode(ivBytes + ct)
        }

        // 1. Encrypt Vidnest envelope with proxy-wrapped clean R2 CDN URL & Hindi audio
        val nonce = "test-nonce-12345"
        val vidnestKey = java.security.MessageDigest.getInstance("SHA-256")
            .digest((nonce + "|K3p8vQ2mX9rL5wZ0fN7bG1sH4tJ6dC9_y8S3wM1nQ5pL2").toByteArray(Charsets.UTF_8))
        val r2ProxyToken = MovieBoxPlayV2Crypto.b64UrlEncode(
            """{"u":"https://pub-abc.r2.dev/movies/27205/master.m3u8","h":{"X-Token":"ok"}}"""
                .toByteArray(Charsets.UTF_8)
        )
        val vidnestPlain = """
            {
              "streams": [
                {"url": "/hls/$r2ProxyToken", "quality": "Auto", "type": "hls", "language": "hi"}
              ],
              "subtitles": [
                {"url": "https://subs.example/hi.vtt", "language": "Hindi"}
              ]
            }
        """.trimIndent()
        val encryptedD = gcmEncrypt(vidnestKey, ByteArray(12) { (it + 1).toByte() }, vidnestPlain.toByteArray(Charsets.UTF_8))
        val decryptedVidnest = FMoviesProvider.decryptVidnestPayload(encryptedD, nonce)
        assertTrue(decryptedVidnest != null && decryptedVidnest.contains(r2ProxyToken))
        val (parsedStreams, parsedSubs) = FMoviesProvider.parseVidnestEnvelope(
            decryptedVidnest!!,
            "FlixHQ",
            "Inception",
            "https://promox.vidnest.fun",
            "https://vidnest.fun"
        )
        assertEquals(1, parsedStreams.size)
        assertEquals("https://pub-abc.r2.dev/movies/27205/master.m3u8", parsedStreams[0].url)
        assertTrue(parsedStreams[0].stripDefaultReferer)
        assertNull(parsedStreams[0].headers["Referer"])
        assertEquals(listOf("hi"), parsedStreams[0].audioLanguages)
        assertEquals(1, parsedSubs.size)

        // 2. Encrypt Vidrock URL (one valid HLS + one PNG-masked trap)
        val vidrockKey = FMoviesProvider.hexToBytes(
            "7f3e9c2a8b5d1f4e6a9c3b7d2e5f8a1c4b6d9e2f5a8c1b4d7e9f2a5c8b1d4e7f"
        )
        val goodVidrockEnc = gcmEncrypt(
            vidrockKey,
            ByteArray(12) { (it + 2).toByte() },
            "https://cdn.vidrock.example/1080/master.m3u8".toByteArray(Charsets.UTF_8)
        )
        val fakePngVidrockEnc = gcmEncrypt(
            vidrockKey,
            ByteArray(12) { (it + 3).toByte() },
            "https://fake.vidrock.example/trap.m3u8".toByteArray(Charsets.UTF_8)
        )
        assertEquals("https://cdn.vidrock.example/1080/master.m3u8", FMoviesProvider.decryptVidrockUrl(goodVidrockEnc))

        // 3. End-to-end extraction with mocked HTTP responses
        val cfFallbackToken = MovieBoxPlayV2Crypto.b64UrlEncode(
            """{"u":"https://direct.cdn.example/inception_1080p.mp4","h":{"X-Cdn":"1"}}""".toByteArray(Charsets.UTF_8)
        )
        val cfWorkerJson = gcmEncrypt(
            vidnestKey,
            ByteArray(12) { (it + 4).toByte() },
            """{"streams":[{"url":"https://worker.example/hls/$cfFallbackToken","quality":"1080p","type":"hls","language":"en"}]}"""
                .toByteArray(Charsets.UTF_8)
        )
        val vidrockApiJson = """
            {
              "Elara": {"url": "$goodVidrockEnc", "language": "Hindi", "type": "hls"},
              "Trap": {"url": "$fakePngVidrockEnc", "language": "English", "type": "hls"}
            }
        """.trimIndent()
        val vdrkSubsJson = """[{"file":"https://sub.vdrk.site/en.vtt","label":"English"}]"""

        FMoviesProvider.httpClientOverrideForTest = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                fun resp(code: Int, body: String, ct: String) = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody(ct.toMediaType()))
                    .build()

                when {
                    url.contains("promox.vidnest.fun/flixhq/") -> {
                        val reqNonce = chain.request().url.queryParameter("_n") ?: nonce
                        val k = java.security.MessageDigest.getInstance("SHA-256")
                            .digest((reqNonce + "|K3p8vQ2mX9rL5wZ0fN7bG1sH4tJ6dC9_y8S3wM1nQ5pL2").toByteArray(Charsets.UTF_8))
                        val payloadD = gcmEncrypt(k, ByteArray(12) { 7 }, vidnestPlain.toByteArray(Charsets.UTF_8))
                        resp(200, """{"d":"$payloadD","n":"$reqNonce"}""", "application/json")
                    }
                    url.contains("promox.vidnest.fun/yflix/") -> {
                        val reqNonce = chain.request().url.queryParameter("_n") ?: nonce
                        val k = java.security.MessageDigest.getInstance("SHA-256")
                            .digest((reqNonce + "|K3p8vQ2mX9rL5wZ0fN7bG1sH4tJ6dC9_y8S3wM1nQ5pL2").toByteArray(Charsets.UTF_8))
                        val fbPayload = """{"streams":[{"url":"https://worker.example/hls/$cfFallbackToken","quality":"1080p","type":"hls","language":"en"}]}"""
                        val payloadD = gcmEncrypt(k, ByteArray(12) { 8 }, fbPayload.toByteArray(Charsets.UTF_8))
                        resp(200, """{"d":"$payloadD","n":"$reqNonce"}""", "application/json")
                    }
                    url.contains("promox.vidnest.fun/") -> resp(404, "{}", "application/json")
                    url.contains("vidrock.net/api/") -> resp(200, vidrockApiJson, "application/json")
                    url.contains("sub.vdrk.site/") -> resp(200, vdrkSubsJson, "application/json")
                    url == "https://pub-abc.r2.dev/movies/27205/master.m3u8" -> resp(
                        200,
                        "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=3840x2160\n2160/index.m3u8\n",
                        "application/vnd.apple.mpegurl"
                    )
                    url == "https://pub-abc.r2.dev/movies/27205/2160/index.m3u8" -> resp(
                        200,
                        "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n",
                        "application/vnd.apple.mpegurl"
                    )
                    url == "https://pub-abc.r2.dev/movies/27205/2160/seg0.ts" -> resp(206, "TSDATA", "video/mp2t")
                    url.startsWith("https://worker.example/hls/") -> resp(403, "Quota exceeded", "text/plain")
                    url == "https://direct.cdn.example/inception_1080p.mp4" -> resp(206, "MP4BYTES", "video/mp4")
                    url == "https://cdn.vidrock.example/1080/master.m3u8" -> resp(
                        200,
                        "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n",
                        "application/vnd.apple.mpegurl"
                    )
                    url == "https://cdn.vidrock.example/1080/seg0.ts" -> resp(206, "TSDATA", "video/mp2t")
                    url == "https://fake.vidrock.example/trap.m3u8" -> resp(
                        200,
                        "#EXTM3U\n#EXTINF:4.0,\nimg.png\n",
                        "application/vnd.apple.mpegurl"
                    )
                    url == "https://fake.vidrock.example/img.png" -> resp(206, "\u0089PNG\r\n\u001a\nIHDR", "image/png")
                    else -> resp(404, "", "text/plain")
                }
            }
            .build()

        val emitted = mutableListOf<String>()
        val extracted = FMoviesProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it.url) }
        )

        // Trap PNG stream filtered out; 3 healthy streams remain (R2 4K HLS, unwrapped MP4 fallback, Vidrock 1080p Hindi)
        assertEquals(3, extracted.size)
        assertEquals(3, emitted.size)
        assertTrue(extracted.none { it.url.contains("fake.vidrock.example") })
        assertTrue(extracted.any { it.url == "https://pub-abc.r2.dev/movies/27205/master.m3u8" && it.qualityBadge == "4K" })
        assertTrue(extracted.any { it.url == "https://direct.cdn.example/inception_1080p.mp4" && it.mediaType == StreamMediaType.PROGRESSIVE })
        assertTrue(extracted.any { it.url == "https://cdn.vidrock.example/1080/master.m3u8" && it.audioLanguages == listOf("hi") })
        assertEquals(2, extracted.first().subtitles.size)
    }

    @Test
    fun vegaPlay_unsealsPowCtrAndXorAndExtractsAllQualitiesAudioAndSubtitles() = runBlocking {
        // 1. Verify XOR pa!~ unsealing directly
        val sealKey = "pa4u-stream-seal-v1"
        val plainSealedUrl = "https://cdn.example.com/range/alt.m3u8"
        val xorBytes = ByteArray(plainSealedUrl.length) { i ->
            (plainSealedUrl[i].code xor sealKey[i % sealKey.length].code).toByte()
        }
        val xorSealed = "pa!~" + String(
            java.util.Base64.getUrlEncoder().withoutPadding().encode(xorBytes),
            Charsets.US_ASCII
        )
        assertEquals(plainSealedUrl, VegaPlayProvider.decodeSealedUrl(xorSealed, sealKey))

        // 2. Build live-spec PoW + SHA-256 CTR patch envelope
        val salt = "testSalt1234"
        val nonce = 42
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val targetHex = md.digest("$salt$nonce".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val secretSuffix = "f7329be5140bfa12d1865b74cb5b39a310bf83344e86a977dce89065d549f926"
        val seed = md.digest("$salt:$nonce:$secretSuffix".toByteArray(Charsets.UTF_8))

        val masterUrl = "https://gothamnet.vip/range/master.jpg"
        val patchPlain = """[[["p","streams",0,"m3u8_url"],"$masterUrl"]]"""
            .toByteArray(Charsets.UTF_8)
        val cipherBytes = ByteArray(patchPlain.size)
        var off = 0
        var blk = 0
        while (off < patchPlain.size) {
            val ctr = byteArrayOf(
                ((blk ushr 24) and 0xFF).toByte(),
                ((blk ushr 16) and 0xFF).toByte(),
                ((blk ushr 8) and 0xFF).toByte(),
                (blk and 0xFF).toByte()
            )
            md.reset()
            md.update(seed)
            md.update(ctr)
            val ks = md.digest()
            val chunk = minOf(32, patchPlain.size - off)
            for (j in 0 until chunk) {
                cipherBytes[off + j] = (patchPlain[off + j].toInt() xor ks[j].toInt()).toByte()
            }
            off += chunk
            blk++
        }
        val b64Cipher = java.util.Base64.getEncoder().encodeToString(cipherBytes)

        val searchJson = """{"ok":true,"items":[{"title":"Inception","imdb_id":"tt1375666","tmdb_id":27205,"key":"tt1375666","year":"2010","type_slug":"movie"}]}"""
        val watchHtml = """
            <script>
            window.__PA_SEAL_KEY__ = "pa4u-stream-seal-v1";
            window.__PA_PLAY__ = {"ok":true,"streams":[{"id":602,"m3u8_url":"","languages":[{"code":"hi","name":"Hindi"},{"code":"en","name":"English"}]}],"k":{"v":2,"s":"$salt","c":"$targetHex","m":500,"b":"$b64Cipher"}};
            </script>
        """.trimIndent()
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="/range/sub_en.css"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Hindi",LANGUAGE="hi",DEFAULT=NO,URI="/range/sub_hi.png"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Hindi (5.1)",LANGUAGE="hi",DEFAULT=YES,CHANNELS="6",URI="/range/a_hi.css"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English (5.1)",LANGUAGE="en",DEFAULT=NO,CHANNELS="6",URI="/range/a_en.png"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Tamil",LANGUAGE="ta",DEFAULT=NO,CHANNELS="2",URI="/range/a_ta.html"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Telugu",LANGUAGE="te",DEFAULT=NO,CHANNELS="2",URI="/range/a_te.js"
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=3840x2160,AUDIO="audio",SUBTITLES="subs",STABLE-VARIANT-ID="4k"
            /range/v_2160.jpg
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080,AUDIO="audio",SUBTITLES="subs",STABLE-VARIANT-ID="1080p"
            /range/v_1080.html
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720,AUDIO="audio",SUBTITLES="subs",STABLE-VARIANT-ID="720p"
            /range/v_720.js
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480,AUDIO="audio",SUBTITLES="subs",STABLE-VARIANT-ID="480p"
            /range/v_480.css
        """.trimIndent()
        val videoVariantM3u = "#EXTM3U\n#EXT-X-VERSION:6\n#EXTINF:10.0,\n/range/seg_0.jpg\n#EXT-X-ENDLIST\n"
        val subEnM3u = "#EXTM3U\n#EXTINF:8880.0,\n/range/sub_en.vtt.jpg\n#EXT-X-ENDLIST\n"
        val subHiM3u = "#EXTM3U\n#EXTINF:8880.0,\n/range/sub_hi.vtt.css\n#EXT-X-ENDLIST\n"
        val vdrkSubsJson = """
            [
              {"file":"https://sub.vdrk.site/en.vtt","label":"English Duplicate"},
              {"file":"https://sub.vdrk.site/es.vtt","label":"Spanish Fallback"}
            ]
        """.trimIndent()

        val recordedCdnHeaders = java.util.concurrent.CopyOnWriteArrayList<String>()
        VegaPlayProvider.httpClientOverrideForTest = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (url.startsWith("https://gothamnet.vip/")) {
                    recordedCdnHeaders.add("${req.header("Referer")}|${req.header("Origin")}")
                }
                fun resp(code: Int, body: String, ct: String) = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody(ct.toMediaType()))
                    .build()

                when {
                    url.startsWith("https://vegaplay.im/api/search.php") ->
                        resp(200, searchJson, "application/json")
                    url == "https://vegaplay.im/watch/tt1375666" ->
                        resp(200, watchHtml, "text/html")
                    url == masterUrl ->
                        resp(200, masterM3u8, "image/jpeg")
                    url.startsWith("https://gothamnet.vip/range/v_") ->
                        resp(200, videoVariantM3u, "text/html")
                    url == "https://gothamnet.vip/range/seg_0.jpg" ->
                        resp(206, "G@FFmpeg-ts-chunk", "image/jpeg")
                    url == "https://gothamnet.vip/range/sub_en.css" ->
                        resp(200, subEnM3u, "text/css")
                    url == "https://gothamnet.vip/range/sub_hi.png" ->
                        resp(200, subHiM3u, "image/png")
                    url.startsWith("https://sub.vdrk.site/") ->
                        resp(200, vdrkSubsJson, "application/json")
                    else -> resp(404, "", "text/plain")
                }
            }
            .build()

        // Deliberately pass imdbId=null to exercise /api/search.php -> /watch/tt1375666 flow
        val emitted = mutableListOf<String>()
        val streams = VegaPlayProvider.extractStreams(
            tmdbId = 27205,
            imdbId = null,
            title = "Inception",
            year = "2010",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it.url) }
        )

        assertEquals(1, streams.size)
        assertEquals(1, emitted.size)
        val stream = streams.first()
        assertEquals("vegaplay", stream.providerId)
        assertEquals("4K", stream.qualityBadge)
        assertEquals(StreamMediaType.HLS, stream.mediaType)
        assertEquals(MimeTypes.APPLICATION_M3U8, stream.mimeType)
        assertTrue(stream.serverName.contains("4K/1080p/720p/480p"))
        assertTrue(stream.isMultiAudio)
        assertEquals(listOf("hi", "en", "ta", "te"), stream.audioLanguages)
        assertTrue(stream.audioInfo.contains("Hindi (5.1)"))
        assertTrue(stream.audioInfo.contains("Tamil"))
        assertTrue(stream.audioInfo.contains("Telugu"))
        assertTrue(stream.stripDefaultReferer)
        assertEquals("https://vegaplay.im/", stream.headers["Referer"])
        assertEquals("https://vegaplay.im", stream.headers["Origin"])
        assertTrue(recordedCdnHeaders.isNotEmpty())
        assertTrue(recordedCdnHeaders.all { it == "https://vegaplay.im/|https://vegaplay.im" })

        // Native VegaPlay English & Hindi VTT tracks + Spanish VDRK fallback (English VDRK duplicate suppressed)
        assertEquals(3, stream.subtitles.size)
        assertEquals("https://gothamnet.vip/range/sub_en.vtt.jpg", stream.subtitles[0].url)
        assertEquals(MimeTypes.TEXT_VTT, stream.subtitles[0].mimeType)
        assertEquals("https://gothamnet.vip/range/sub_hi.vtt.css", stream.subtitles[1].url)
        assertEquals("https://sub.vdrk.site/es.vtt", stream.subtitles[2].url)
    }
}
