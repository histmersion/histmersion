package com.histmersion.config.plugins

import com.histmersion.plugin.api.Registry
import com.histmersion.util.plugins.{CopyLimit, FetchOrder}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class FetchChainConfigSuite extends FunSuite:
  private def read(chain: String, allow: Boolean) =
    FetchChainConfig.settings(
      ConfigFactory.parseString(
        s"histmersion.acquire { chain = \"$chain\", allow-unauthorised = ${allow.toString}, contact-email = \"\", " +
          "download.max-bytes = 2048 }"
      )
    )

  test("download.max-bytes is the largest copy the host downloads for a fetcher"):
    assertEquals(read("a", allow = false).map(_.largest), Right(CopyLimit(2048L)))
    assertEquals(CopyLimit(2048L).admits(IArray.fill[Byte](2048)(1)), CopyLimit.Fit.Within)
    assertEquals(CopyLimit(2048L).admits(IArray.fill[Byte](2049)(1)), CopyLimit.Fit.Larger)

  test("the chain is a comma-separated list of fetcher ids, blanks and repeats dropped"):
    assertEquals(
      read(" archive-org, unpaywall,,core ,unpaywall", allow = false).map(_.order),
      Right(Vector("archive-org", "unpaywall", "core").map(Registry.Id.of))
    )
    assertEquals(read("", allow = false).map(_.order), Right(Vector.empty))

  test("allow-unauthorised reads as the chain's allowance"):
    assertEquals(read("a", allow = false).map(_.unauthorised), Right(FetchOrder.Unauthorised.Withheld))
    assertEquals(read("a", allow = true).map(_.unauthorised), Right(FetchOrder.Unauthorised.Allowed))
