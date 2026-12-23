package com.histmersion
package domain.library.collections

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object CollectionWording:
  def problem(problem: Collection.Problem): WireProblem =
    val (kind, message) = problem match
      case Collection.Problem.Unregistered(name) =>
        (
          WireProblem.Case("NoCollection"),
          s"no source collection '${name.shown}' is registered on this server — its plugin is off or not installed"
        )
      case Collection.Problem.Unlinked(citekey) =>
        (
          WireProblem.Case("Unlinked"),
          s"'${citekey.shown}' has no Calibre entry yet — use `histmersion library push calibre`"
        )
      case Collection.Problem.Missing(name, id) => (WireProblem.Case("Missing"), s"no ${name.shown} item '${id.shown}'")
      case Collection.Problem.Linking(name)     =>
        (WireProblem.Case("Linking"), s"the library links sources to Calibre only, not to '${name.shown}'")
      case Collection.Problem.QueryRequired        => (WireProblem.Case("QueryRequired"), "give a query, or --unlinked")
      case Collection.Problem.LimitPositive        => (WireProblem.Case("LimitPositive"), "limit must be positive")
      case Collection.Problem.MetadataRequired(id) =>
        (WireProblem.Case("MetadataRequired"), s"Calibre id ${id.shown} needs a nonblank title and author")
      case Collection.Problem.Collision(citekey, id) =>
        (
          WireProblem.Case("Collision"),
          s"the generated citekey '${citekey.shown}' already belongs to another record — pass an explicit citekey to import ${id.shown} into it on purpose"
        )
      case Collection.Problem.LendingOnly(id) =>
        (
          WireProblem.Case("LendingOnly"),
          s"'${id.shown}' is a lending-only item — borrow it on archive.org; it is not downloadable here (no DRM circumvention)"
        )
      case Collection.Problem.NoCitekey(id) =>
        (WireProblem.Case("NoCitekey"), s"no citekey could be generated for '${id.shown}' — pass an explicit citekey")
      case Collection.Problem.NoAuthors(citekey) =>
        (
          WireProblem.Case("NoAuthors"),
          s"'${citekey.shown}' names no author, and Calibre needs one: patch the source's metadata.authors first"
        )
      case Collection.Problem.HostFile(name) =>
        (
          WireProblem.Case("HostFile"),
          s"the server pushes a source's stored original to '${name.shown}'; a file of your own machine is pushed " +
            s"by the CLI's own collection: histmersion library ${name.shown} push --file <path>"
        )
    WireProblem(WireProblem.Group("collection"), kind, WireProblem.Text.lift.carried(Line.of(message)))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[CollectionWording] def of(text: String): Line = carry(text)
