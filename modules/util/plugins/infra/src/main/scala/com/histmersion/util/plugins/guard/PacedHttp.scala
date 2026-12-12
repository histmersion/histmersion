package com.histmersion
package util.plugins.guard

import plugin.api.{Http, Plugin}
import util.runtime.RateGate

final class PacedHttp(client: Http^, gate: RateGate) extends Http:
  def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
    gate.enter()
    client.get(url, headers)
