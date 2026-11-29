package com.histmersion
package util.data.mirror

import org.yaml.snakeyaml.{DumperOptions, Yaml}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Json, "writes a mirror note's YAML frontmatter")
final case class Frontmatter(fields: List[(Frontmatter.Key, Any)]):

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def yaml: Frontmatter.Block =
    val m = new java.util.LinkedHashMap[String, Any]()
    fields.foreach((k, v) => m.put(k.value, v))
    val opts = new DumperOptions()
    opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK)
    opts.setSplitLines(false)
    Frontmatter.Block(new Yaml(opts).dump(m))

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def note(body: Option[Frontmatter.NoteBody]): Frontmatter.Note =
    Frontmatter.Note(s"---\n${yaml.value}---\n" + body.fold("")(b => s"\n${b.value}\n"))

object Frontmatter:
  type Block = Block.T
  object Block extends Newtype[String, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
  type NoteBody = NoteBody.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object NoteBody extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]
