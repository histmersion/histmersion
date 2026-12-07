package com.histmersion.upstreams.pmc

import scala.language.experimental.separationChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Plugin}
import munit.FunSuite

final class RecordSuite extends FunSuite:
  private def body(text: String): Http.Answer.Body =
    Http.Answer.Body.of(Text.utf8Bytes(text))

  test("the latest version of a PMCID's metadata in a bucket listing"):
    val listing = "<ListBucketResult><Contents><Key>metadata/PMC6091220.1.json</Key></Contents>" +
      "<Contents><Key>metadata/PMC6091220.3.json</Key></Contents><Contents><Key>metadata/PMC60912201.9.json</Key>" +
      "</Contents></ListBucketResult>"
    assertEquals(Record.latest(Record.Pmcid("PMC6091220"), body(listing)), Some(Record.Version(3)))
    assertEquals(Record.latest(Record.Pmcid("PMC1"), body(listing)), None)

  test("a record names its licence and its PDF and XML copies with their MD5"):
    val record =
      """{"pmcid":"PMC6936844","license_code":"CC BY",""" +
        """"pdf_url":"s3://pmc-oa-opendata/PMC6936844.1/PMC6936844.1.pdf?md5=A12D2608A2460D0C22BDFC4B6332B299",""" +
        """"xml_url":"s3://pmc-oa-opendata/PMC6936844.1/PMC6936844.1.xml"}"""
    assertEquals(
      Record.read(body(record)),
      Right(
        Some(
          Record(
            Record.Pmcid("PMC6936844"),
            Some(Record.Licence("CC BY")),
            pdf = Some(
              Record.Copy(
                Record.Copy.Key("PMC6936844.1/PMC6936844.1.pdf"),
                Some(Record.Copy.Md5("a12d2608a2460d0c22bdfc4b6332b299"))
              )
            ),
            xml = Some(Record.Copy(Record.Copy.Key("PMC6936844.1/PMC6936844.1.xml"), None))
          )
        )
      )
    )

  test("a copy outside the article's folder, or a record without a PMCID, is none; not JSON is garbled"):
    assertEquals(Record.Copy.of("s3://pmc-oa-opendata/../etc/passwd"), None)
    assertEquals(Record.Copy.of("https://pmc-oa-opendata.s3.amazonaws.com/PMC1.1/a.pdf"), None)
    assertEquals(Record.read(body("""{"pmcid":"6936844"}""")), Right(None))
    assertEquals(Record.read(body("<xml/>")), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)))
