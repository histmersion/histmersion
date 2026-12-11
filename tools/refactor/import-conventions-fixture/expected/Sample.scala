package com.histmersion
package samples

import api.kernel.{Markdown, WireConfig}
import WireConfig.given

import fixture.external.External

import java.time.Instant

import scala.util.Try

final class Sample:
  def example: (Markdown, External, Instant, Try[String]) =
    (new Markdown, new External, Instant.EPOCH, Try(summon[String]))
