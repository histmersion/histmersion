package com.histmersion.config.personal

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.personal.Note
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PersonalConfigSuite extends FunSuite:
  private def read(limit: String, length: String): Either[ConfigDecodingError, PersonalConfig] =
    PersonalConfig.settings(
      ConfigFactory.parseString(s"histmersion { personal { list-limit = $limit, note-length = $length } }")
    )

  private def refusedUnder(key: String)(read: Either[ConfigDecodingError, PersonalConfig]): Unit = read match
    case Left(refused) => assert(refused.getMessage.contains(key), refused.getMessage)
    case Right(read)   => fail(read.toString)

  test("histmersion.personal.list-limit reads as the lists' page size, note-length as the longest note"):
    assertEquals(
      read(limit = "200", length = "50000").map(config => (config.listLimit, config.noteLength)),
      Right((Paging.Size(200), Note.Length(50000)))
    )

  test("a list limit outside one to a thousand is refused under its key"):
    Vector("0", "1001").foreach(limit =>
      refusedUnder("histmersion.personal.list-limit")(read(limit = limit, length = "50000"))
    )

  test("a note length below one is refused under its key"):
    Vector("0", "-5").foreach(length =>
      refusedUnder("histmersion.personal.note-length")(read(limit = "200", length = length))
    )
