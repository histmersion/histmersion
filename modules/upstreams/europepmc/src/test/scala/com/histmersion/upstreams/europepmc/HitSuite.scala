package com.histmersion.upstreams.europepmc

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import munit.FunSuite

final class HitSuite extends FunSuite:
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))

  private val doi = SourceFetcher.Work.Doi("10.1126/Science.AAR7711")

  private val answer =
    """{"resultList":{"result":[{"doi":"10.1/other","pmcid":"PMC1"},""" +
      """{"doi":"https://doi.org/10.1126/science.aar7711","pmcid":"pmc6748862","fullTextUrlList":{"fullTextUrl":[""" +
      Vector(
        """{"availabilityCode":"S","documentStyle":"doi","url":"https://doi.org/10.1126/science.aar7711"}""",
        """{"availabilityCode":"F","documentStyle":"html","url":"https://europepmc.org/articles/PMC6748862"}""",
        """{"availabilityCode":"F","documentStyle":"pdf","url":"https://europepmc.org/articles/PMC6748862?pdf=render"}""",
        """{"availabilityCode":"oa","documentStyle":"PDF","url":"https://europepmc.org/articles/PMC6748862?pdf=render"}""",
        """{"availabilityCode":"S","documentStyle":"pdf","url":"https://publisher.zq.example/a.pdf"}""",
        """{"availabilityCode":"OA","documentStyle":"pdf","url":"ftp://mirror.zq.example/a.pdf"}"""
      ).mkString(",") + "]}}]}}"

  test("the result with the work's DOI, its PMCID and its free PDF links, once each"):
    assertEquals(
      Hit.read(doi, body(answer)),
      Right(
        Some(
          Hit(
            Some(Hit.Pmcid("PMC6748862")),
            Vector(Hit.Pdf("https://europepmc.org/articles/PMC6748862?pdf=render"))
          )
        )
      )
    )

  test("no result with the work's DOI is no hit; a malformed PMCID is none"):
    assertEquals(Hit.read(doi, body("""{"resultList":{"result":[{"doi":"10.1/other"}]}}""")), Right(None))
    assertEquals(Hit.read(doi, body("""{"hitCount":0}""")), Right(None))
    assertEquals(
      Hit.read(doi, body("""{"resultList":{"result":[{"doi":"10.1126/science.aar7711","pmcid":"6748862"}]}}""")),
      Right(Some(Hit(None, Vector.empty)))
    )

  test("an answer that is not JSON is garbled"):
    assertEquals(Hit.read(doi, body("<html>")), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))
