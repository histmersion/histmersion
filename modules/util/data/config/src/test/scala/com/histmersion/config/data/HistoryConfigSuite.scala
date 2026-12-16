package com.histmersion
package config.data

import util.data.exchange.{Bundle, History}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class HistoryConfigSuite extends FunSuite:
  private def config = ConfigFactory.parseString("""histmersion.merge-history {
    list-limit = 50
    ledger-limit = 200
    queue-label-chars = 60
  }""")

  test("history query and label defaults become typed service settings"):
    val settings = HistoryConfig.read(config).fold(error => fail(error.toString), identity)
    assertEquals(
      settings,
      History.Settings(listLimit = Bundle.PageSize(50), ledgerLimit = Bundle.PageSize(200), History.Characters(60))
    )

  test("history limits and Unicode character budgets accept overrides and reject zero"):
    val changed = ConfigFactory.parseString("histmersion.merge-history.queue-label-chars = 3").withFallback(config)
    val settings = HistoryConfig.read(changed).fold(error => fail(error.toString), identity)
    assertEquals(
      History.Characters.first(settings.queueLabelChars, Vector("a", "😀", "b", "c")),
      Vector("a", "😀", "b")
    )
    Vector("list-limit", "ledger-limit", "queue-label-chars").foreach { key =>
      val invalid = ConfigFactory.parseString(s"histmersion.merge-history.$key = 0").withFallback(config)
      assert(HistoryConfig.read(invalid).isLeft)
    }
