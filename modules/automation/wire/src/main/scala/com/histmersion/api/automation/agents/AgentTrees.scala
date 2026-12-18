package com.histmersion
package api.automation.agents

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("GenerateResult")
final case class AgentTrees(
    dir: AgentTrees.Dir,
    runtimes: Vector[AgentTrees.Runtime],
    files: AgentTrees.Count,
    written: AgentTrees.Count,
    removed: AgentTrees.Count,
    definitions: AgentTrees.Definitions
) derives KindlingsJsonValueCodec,
      KindlingsSchema:
  def markdown: Markdown =
    Markdown.lines(
      Vector(
        s"Generated ${runtimes.map(_.shown).mkString(", ")} in ${dir.shown}: ${files.shown} file(s), " +
          s"${written.shown} written, ${removed.shown} removed (definitions ${definitions.shown.take(12)})."
      )
    )

object AgentTrees:
  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]

  type Runtime = Runtime.T
  object Runtime extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Definitions = Definitions.T
  object Definitions extends Newtype[String, Pure]

  type Out = Out.T
  object Out extends Newtype[String, Pure]

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("GenerateRequest")
    final case class Generate(runtimes: Option[Vector[Runtime]], out: Option[Out])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

  export Asked.Generate
