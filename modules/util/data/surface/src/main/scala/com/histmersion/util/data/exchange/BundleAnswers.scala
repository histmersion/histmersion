package com.histmersion
package util.data.exchange

import api.kernel.problem.Problem

object BundleAnswers:
  def wire(problem: Bundle.Refused): Problem =
    val (kind, message) = problem match
      case Bundle.Refused.MissingBinding(_, _) =>
        (Problem.Case("MissingBinding"), Problem.Text("the bundle owner has no bound export or record decoder"))
      case Bundle.Refused.UnexpectedEntry(_) =>
        (Problem.Case("UnexpectedEntry"), Problem.Text("the bundle contains an unknown entry"))
      case Bundle.Refused.DuplicateEntry(_) =>
        (Problem.Case("DuplicateEntry"), Problem.Text("the bundle repeats an archive entry"))
      case Bundle.Refused.MissingEntry(_) =>
        (Problem.Case("MissingEntry"), Problem.Text("a listed bundle entry is missing"))
      case Bundle.Refused.InvalidPath(_) =>
        (Problem.Case("InvalidPath"), Problem.Text("an archive path is not confined to the bundle"))
      case Bundle.Refused.Checksum(_) =>
        (Problem.Case("Checksum"), Problem.Text("a record, file or blob checksum differs"))
      case Bundle.Refused.InvalidRecord(_, _) =>
        (Problem.Case("InvalidRecord"), Problem.Text("a bundle record cannot be decoded"))
      case Bundle.Refused.UncorrectableSpan(entry, line, field, _) =>
        (
          Problem.Case("UncorrectableSpan"),
          Problem.Text.lift.carried(
            PlanQuestions.Text.read(
              s"$entry line $line: its $field is no span of historical years even after reading a year 0 as 1 or -1 " +
                "and a start before -10000000 as -10000000; correct that line of the bundle by hand"
            )
          )
        )
      case Bundle.Refused.OpenSpan(entry, line, field) =>
        (
          Problem.Case("OpenSpan"),
          Problem.Text.lift.carried(
            PlanQuestions.Text.read(
              s"$entry line $line: its $field has an open start or end, and this kind of record keeps only a " +
                "closed period; give that line of the bundle both years, or drop its period, by hand"
            )
          )
        )
      case Bundle.Refused.MissingBlob(_) => (Problem.Case("MissingBlob"), Problem.Text("a referenced blob is missing"))
      case Bundle.Refused.UnusedBlob(_)  => (Problem.Case("UnusedBlob"), Problem.Text("a blob has no referring record"))
      case Bundle.Refused.DuplicateRecord(_) =>
        (Problem.Case("DuplicateRecord"), Problem.Text("the bundle repeats a record identity"))
      case Bundle.Refused.DanglingRecord(_) =>
        (Problem.Case("DanglingRecord"), Problem.Text("a whole bundle refers to a record it does not carry"))
      case Bundle.Refused.MissingReference(entry, missing) =>
        (
          Problem.Case("MissingReference"),
          Problem.Text.lift.carried(
            PlanQuestions.Text.read(
              s"$entry: its records point at $missing places this database does not hold and the bundle does not " +
                "carry (the gazetteer here differs from the bundle's); load the same gazetteer first, then import"
            )
          )
        )
      case Bundle.Refused.Orphan(_) =>
        (Problem.Case("Orphan"), Problem.Text("a staging directory has no valid lease; its files were retained"))
      case Bundle.Refused.InvalidManifest =>
        (Problem.Case("InvalidManifest"), Problem.Text("the bundle manifest is invalid"))
      case Bundle.Refused.InvalidHeader =>
        (Problem.Case("InvalidHeader"), Problem.Text("the tar header, padding or end marker is invalid"))
      case Bundle.Refused.InvalidCompression =>
        (Problem.Case("InvalidCompression"), Problem.Text("the gzip stream is invalid"))
      case Bundle.Refused.Truncated =>
        (Problem.Case("Truncated"), Problem.Text("the bundle ended before its declared length"))
      case Bundle.Refused.SizeExceeded =>
        (Problem.Case("SizeExceeded"), Problem.Text("the bundle exceeds a configured byte limit"))
      case Bundle.Refused.ManifestFirst =>
        (Problem.Case("ManifestFirst"), Problem.Text("manifest.json must be the first entry"))
      case Bundle.Refused.ConcurrentSnapshot =>
        (Problem.Case("ConcurrentSnapshot"), Problem.Text("the owner snapshot changed while the export was staged"))
      case Bundle.Refused.InvalidPage =>
        (Problem.Case("InvalidPage"), Problem.Text("an owner returned an oversized or unordered page"))
      case Bundle.Refused.Closed           => (Problem.Case("Closed"), Problem.Text("the bundle stream is closed"))
      case Bundle.Refused.UnknownFormat(_) =>
        (Problem.Case("UnknownFormat"), Problem.Text("the manifest names another archive format"))
      case Bundle.Refused.NewerFormat(_) =>
        (Problem.Case("NewerFormat"), Problem.Text("the bundle needs a newer format reader"))
      case Bundle.Refused.InvalidSchema(_) =>
        (Problem.Case("InvalidSchema"), Problem.Text("the manifest schema version is unreadable"))
      case Bundle.Refused.NewerSchema(_) =>
        (Problem.Case("NewerSchema"), Problem.Text("the bundle needs a newer database schema"))
    Problem(Problem.Group("bundle"), kind, message)
