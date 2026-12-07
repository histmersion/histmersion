package com.histmersion.upstreams.openalex

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Plugin}
import munit.FunSuite

final class OpenAlexSuite extends FunSuite:
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))

  test("the best location first, then the open-access URL, then every location's PDF, each once, with its licence"):
    val answer =
      """{"open_access":{"oa_url":"https://repo.zq.example/b.pdf"},""" +
        """"best_oa_location":{"pdf_url":"https://journal.zq.example/a.pdf","license":"cc-by"},""" +
        """"locations":[{"pdf_url":"https://journal.zq.example/a.pdf","license":"cc-by"},""" +
        """{"pdf_url":null,"landing_page_url":"https://doi.org/10.1/x"},""" +
        """{"pdf_url":"https://repo.zq.example/c.pdf","license":null}]}"""
    assertEquals(
      OpenAlex.read(body(answer)),
      Right(
        Vector(
          OpenAlex.Location(
            OpenAlex.Location.Pdf("https://journal.zq.example/a.pdf"),
            Some(OpenAlex.Location.Licence("cc-by"))
          ),
          OpenAlex.Location(OpenAlex.Location.Pdf("https://repo.zq.example/b.pdf"), None),
          OpenAlex.Location(OpenAlex.Location.Pdf("https://repo.zq.example/c.pdf"), None)
        )
      )
    )

  test("a closed work has no locations; an answer that is not JSON is garbled"):
    assertEquals(
      OpenAlex.read(body("""{"open_access":{"oa_url":null},"best_oa_location":null,"locations":[]}""")),
      Right(Vector.empty)
    )
    assertEquals(OpenAlex.read(body("<html>")), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))
