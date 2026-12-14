package com.histmersion
package domain.media.assets

import api.kernel.problem.Problem as WireProblem
import api.kernel.time.Year as WireYear
import domain.media.covers.CoverService
import domain.media.links.AssetLink
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object MediaWording:
  def cover(problem: CoverService.Problem): WireProblem = problem match
    case CoverService.Problem.Provider =>
      entry(
        WireProblem.Case("CoverProvider"),
        Line.of("a cover is uploaded from calibre only (Open Library's come through `media covers`)")
      )
    case CoverService.Problem.MissingKey =>
      entry(WireProblem.Case("CoverKey"), Line.of("the cover's key (its Calibre id) is missing"))
    case CoverService.Problem.Empty           => entry(WireProblem.Case("CoverEmpty"), Line.of("the cover is empty"))
    case CoverService.Problem.Oversized(size) =>
      entry(WireProblem.Case("CoverOversized"), Line.of(s"the cover is ${size.shown} bytes, more than media.max-bytes"))
    case CoverService.Problem.NotImage =>
      entry(WireProblem.Case("CoverNotImage"), Line.of("the cover is not a JPEG, PNG, GIF or WebP image"))

  def iiif(problem: Iiif.Problem): WireProblem = problem match
    case Iiif.Problem.Region   => entry(WireProblem.Case("Region"), Line.of("Invalid IIIF region"))
    case Iiif.Problem.Size     => entry(WireProblem.Case("Size"), Line.of("Invalid IIIF size"))
    case Iiif.Problem.Format   => entry(WireProblem.Case("Format"), Line.of("Invalid IIIF format"))
    case Iiif.Problem.Rotation => entry(WireProblem.Case("Rotation"), Line.of("Only zero IIIF rotation is supported"))
    case Iiif.Problem.Outside  => entry(WireProblem.Case("Outside"), Line.of("The IIIF region lies outside the image"))
    case Iiif.Problem.Budget   =>
      entry(WireProblem.Case("Budget"), Line.of("The IIIF image exceeds the configured image budget"))
    case Iiif.Problem.Corrupt  => entry(WireProblem.Case("Corrupt"), Line.of("The image cannot be decoded"))
    case Iiif.Problem.Encoding => entry(WireProblem.Case("Encoding"), Line.of("The image cannot be encoded"))

  def iiifRequest(problem: IiifControllers.Problem): WireProblem = problem match
    case IiifControllers.Problem.NoAsset(source, name) =>
      entry(WireProblem.Case("NoAsset"), Line.of(s"no asset name '${source.shown}/${name.shown}'"))
    case IiifControllers.Problem.Invalid(reason, input) =>
      val text = reason match
        case Iiif.Problem.Region => s"'${input.shown}' is not an IIIF region (e.g. full, 10,20,300,400)"
        case Iiif.Problem.Size   => s"'${input.shown}' is not an IIIF size (e.g. max, 300,, ,200, 300,200, !300,200)"
        case Iiif.Problem.Format =>
          s"'${input.shown.stripPrefix("default.").trim.toLowerCase(Locale.ROOT)}' is not an IIIF format (e.g. jpg, png)"
        case Iiif.Problem.Rotation => s"'${input.shown}' is not an IIIF rotation (choose from 0)"
        case Iiif.Problem.Outside | Iiif.Problem.Budget | Iiif.Problem.Corrupt | Iiif.Problem.Encoding =>
          s"Invalid IIIF image request '${input.shown}'"
      entry(WireProblem.Case("Unreadable"), Line.of(text))

  def link(problem: AssetLink.Problem): WireProblem = problem match
    case AssetLink.Problem.Missing(number) =>
      entry(WireProblem.Case("MissingLink"), Line.of(s"No asset link #${number.shown}"))

  def asset(problem: Asset.Problem): WireProblem = problem match
    case Asset.Problem.InvalidSource(source) =>
      entry(WireProblem.Case("InvalidSource"), Line.of(s"'${source.shown}' is not a valid citekey"))
    case Asset.Problem.InvertedPeriod =>
      entry(WireProblem.Case("InvertedPeriod"), Line.of("periodStart must not follow periodEnd"))
    case Asset.Problem.InvertedFigurePeriod(source, name, start, end) =>
      entry(
        WireProblem.Case("InvertedPeriod"),
        Line.of(
          s"asset '${source.shown}/${name.shown}': the period would start (${WireYear.reckoned(WireYear.lift.carried(start))}) after it ends (${WireYear.reckoned(WireYear.lift.carried(end))})"
        )
      )
    case Asset.Problem.Missing(uid) => entry(WireProblem.Case("Missing"), Line.of(s"No picture '${uid.shown}'"))
    case Asset.Problem.MissingFigure(source, name) =>
      entry(WireProblem.Case("MissingFigure"), Line.of(s"No asset '${source.shown}/${name.shown}'"))
    case Asset.Problem.MissingSource(source) =>
      entry(WireProblem.Case("MissingSource"), Line.of(s"No source '${source.shown}'"))
    case Asset.Problem.MissingTarget(target) =>
      entry(WireProblem.Case("MissingTarget"), Line.of(s"No picture target '${target.key.shown}'"))
    case Asset.Problem.MissingThumbnail(uid) =>
      entry(WireProblem.Case("MissingThumbnail"), Line.of(s"No picture '${uid.shown}'"))
    case Asset.Problem.EmptyGeometry(uid) =>
      entry(WireProblem.Case("EmptyGeometry"), Line.of(s"Picture '${uid.shown}' has empty stored geometry"))
    case Asset.Problem.Conflict(uid) =>
      entry(
        WireProblem.Case("Conflict"),
        Line.of(s"Picture '${uid.shown}' changed; read its current revision before retrying")
      )

  def request(problem: PictureControllers.Problem): WireProblem = problem match
    case PictureControllers.Problem.Malformed(newtype) =>
      entry(WireProblem.Case("Malformed"), Line.of(s"The picture request has an invalid ${newtype.text}"))
    case PictureControllers.Problem.NoPicture(asked) =>
      entry(WireProblem.Case("Missing"), Line.of(s"No picture '${asked.shown}'"))

  private def entry(problemCase: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("media"), problemCase, WireProblem.Text.lift.carried(line))

  def figure(problem: FigureControllers.Problem): WireProblem = problem match
    case FigureControllers.Problem.Malformed(newtype) =>
      entry(WireProblem.Case("Malformed"), Line.of(s"The figure request has an invalid ${newtype.text}"))
    case FigureControllers.Problem.NoFile(source, name) =>
      entry(WireProblem.Case("MissingFile"), Line.of(s"No asset '${name.shown}' for '${source.shown}'"))

  def upload(problem: FigureUploads.Problem): WireProblem = problem match
    case FigureUploads.Problem.InvalidBase64(name, reason) =>
      entry(WireProblem.Case("InvalidBase64"), Line.of(s"asset '${name.shown}': not valid base64 (${reason.shown})"))
    case FigureUploads.Problem.Unusable(name, size, limit) =>
      if size == Bytes.Size(0L) then entry(WireProblem.Case("Empty"), Line.of(s"asset '${name.shown}': empty"))
      else
        entry(
          WireProblem.Case("TooLarge"),
          Line.of(s"asset '${name.shown}': ${size.shown} bytes exceeds ${limit.shown}")
        )

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[MediaWording] def of(text: String): Line = carry(text)
