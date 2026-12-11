package com.histmersion
package plugin.api

import scala.language.experimental.safe

object GazetteerRef:
  type Scheme = Scheme.T
  object Scheme extends Plugin.Value[String]
  type Id = Id.T
  object Id extends Plugin.Value[String]
