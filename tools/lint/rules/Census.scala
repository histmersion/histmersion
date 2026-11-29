package com.histmersion.linting

import metaconfig.Configured
import scala.meta.*
import scalafix.lint.LintSeverity
import scalafix.v1.*

/** Measurement only (tools/lint/census.conf): one info diagnostic per guideline toleration, naming the findings it
  * covers, so a batch can pick the tolerations whose findings share one mechanical shape. Never part of lint.conf.
  */
object Census:

  def covers(findings: List[Finding], mark: Mark, defs: List[Tree]): List[Finding] =
    findings.filter(f =>
      f.rule == mark.rule && (Tolerance.encloses(mark.owner, f.pos) || (mark.topLevel && Tolerance.outside(f, defs)))
    )

  def report(findings: List[Finding], tree: Tree, owned: Set[String]): Patch =
    val defs = Tolerance.definitions(tree)
    Tolerance
      .marks(tree)
      .filter(m => owned(m.rule))
      .map { m =>
        val of = covers(findings, m, defs)
        val detail = of.map(f => s"${f.pos.startLine + 1}:${f.message}").mkString(" | ")
        Patch.lint(Diagnostic(m.rule, s"census ${of.size} $detail", m.annotation.pos, severity = LintSeverity.Info))
      }
      .asPatch

final class GuidelineCensus(scalaVersion: String) extends SemanticRule("GuidelineCensus"):
  def this() = this("")

  override def withConfiguration(config: Configuration): Configured[Rule] =
    Configured.ok(new GuidelineCensus(config.scalaVersion))

  override def fix(using doc: SemanticDocument): Patch =
    Census.report(Guidelines.findings(doc, scalaVersion), doc.tree, Guidelines.Owned)
