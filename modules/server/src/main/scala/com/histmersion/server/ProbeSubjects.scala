package com.histmersion
package server

import api.automation.models.ProbeInfo
import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import domain.automation.agents.generation.{CanonicalFiles, ToolStyle}
import domain.automation.models.{ProviderControllers, ToolLoop}
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers}
import domain.library.sources.SourceService
import util.data.exchange.Fingerprint
import util.nonempty.NonEmptyVector

final class ProbeSubjects(sources: SourceService, offered: Vector[ToolName]) extends ProviderControllers.Subjects:
  def subject(citekey: ProbeInfo.Citekey): Either[Problems, ProviderControllers.Subject] =
    for
      named <- Citekey.lift
        .parsed(citekey)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      source <- sources.get(named)
    yield ProviderControllers.Subject(
      ProbeInfo.Citekey.lift.carried(source.citekey),
      ProbeInfo.Title.lift.carried(source.title),
      source.year.map(ProbeInfo.Year.lift.carried(_))
    )

  def matches(subject: ProviderControllers.Subject, answer: ProbeInfo.Answer): ProbeInfo.Matches =
    val recorded = Fingerprint.of(Fingerprint.Text.lift.carried(subject.title))
    val answered = Fingerprint.of(Fingerprint.Text.lift.carried(answer.title))
    if recorded == answered && answer.year == subject.year then ProbeInfo.Matches.Matches
    else ProbeInfo.Matches.Differs

  def system: Either[Problems, ToolLoop.System] =
    for
      canonical <- CanonicalFiles.bundled(offered, AgentRole.values.toVector)
      definition <- canonical.definitions
        .find(_.name == AgentDefinition.Probe.name)
        .toRight(NonEmptyVector.one(ProviderControllers.Problem.Undefined))
      prompt <- canonical.system(definition, ToolStyle.Bare)
    yield ToolLoop.System.lift.carried(prompt)
