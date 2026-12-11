package com.histmersion
package samples

import scala.util.Try
import com.histmersion.api.kernel.{Markdown, WireConfig}
import java.time.Instant
import fixture.external.External
import WireConfig.given

final class Sample:
  def example: (Markdown, External, Instant, Try[String]) =
    (new Markdown, new External, Instant.EPOCH, Try(summon[String]))
