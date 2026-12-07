package com.histmersion.upstreams.unpaywall

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Plugin}
import munit.FunSuite

final class UnpaywallSuite extends FunSuite:
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))

  test("the best location's PDF first, then every other location's, each once, with its licence"):
    val answer =
      """{"best_oa_location":{"url_for_pdf":"https://repo.zq.example/a.pdf","license":"cc-by"},""" +
        """"oa_locations":[{"url_for_pdf":"https://repo.zq.example/a.pdf","license":"cc-by"},""" +
        """{"url_for_pdf":null,"url":"https://repo.zq.example/landing"},""" +
        """{"url_for_pdf":"https://mirror.zq.example/b.pdf"}]}"""
    assertEquals(
      Unpaywall.read(body(answer)),
      Right(
        Vector(
          Unpaywall.Location(
            Unpaywall.Location.Pdf("https://repo.zq.example/a.pdf"),
            Some(Unpaywall.Location.Licence("cc-by"))
          ),
          Unpaywall.Location(Unpaywall.Location.Pdf("https://mirror.zq.example/b.pdf"), None)
        )
      )
    )

  test("a closed work has no locations; an answer that is not JSON is garbled"):
    assertEquals(Unpaywall.read(body("""{"best_oa_location":null,"oa_locations":[]}""")), Right(Vector.empty))
    assertEquals(Unpaywall.read(body("<html>")), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))
