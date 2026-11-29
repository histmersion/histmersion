package com.histmersion
package api
package problem

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec

import com.histmersion.util.json.JsonCodec
import json.NewtypeCodecs.given
import util.problem.Problem.Content

private[problem] object ContentCodec:

  lazy val content: JsonValueCodec[Content] = JsonCodec.derivedWords[Content]
