package com.histmersion.config.personal

import com.histmersion.domain.kernel.paging.Paging
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PersonalConfigSuite extends FunSuite:
  private def read(limit: String): Either[ConfigDecodingError, PersonalConfig] =
    PersonalConfig.settings(ConfigFactory.parseString(s"histmersion { personal { list-limit = $limit } }"))

  test("histmersion.personal.list-limit reads as the lists' page size"):
    assertEquals(read("200").map(_.listLimit), Right(Paging.Size(200)))

  test("a list limit outside one to a thousand is refused under its key"):
    Vector("0", "1001").foreach { limit =>
      read(limit) match
        case Left(refused) =>
          assert(refused.getMessage.contains("histmersion.personal.list-limit"), refused.getMessage)
        case Right(read) => fail(read.toString)
    }
