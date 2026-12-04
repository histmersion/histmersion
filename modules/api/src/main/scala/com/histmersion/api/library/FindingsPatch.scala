package com.histmersion
package api.library
import scala.annotation.tailrec
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema
import com.histmersion.api.StrictJson
import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.RefinedType

final case class FindingsPatch(
    add: List[Finding.Input] = Nil,
    remove: List[FindingsPatch.Remove] = Nil,
    replace: Option[List[Finding.Input]] = None
) derives StrictJson,
      KindlingsSchema,
      api.json.Schema
object FindingsPatch:

  type Remove = Remove.T
  object Remove extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Remove = Remove(s"$wire")
