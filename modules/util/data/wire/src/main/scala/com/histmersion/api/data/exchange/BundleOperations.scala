package com.histmersion
package api.data.exchange

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import sttp.tapir.{path, query}

sealed trait BundleOperations[I, O]

object BundleOperations extends Catalogue[BundleOperations], Rendered[BundleOperations]:
  case object Export extends BundleOperations[Option[Bundle.Time], Unit] with Requires[Permission.SettingsWrite]
  case object Stage extends BundleOperations[Option[Bundle.Time], Bundle.Export] with Requires[Permission.SettingsWrite]
  case object Download extends BundleOperations[Bundle.Digest, Bundle.Export] with Requires[Permission.SettingsRead]
  case object Verify extends BundleOperations[Unit, Bundle.Verified] with Requires[Permission.SettingsRead]
  case object Upload extends BundleOperations[Unit, Bundle.Upload] with Requires[Permission.SettingsWrite]
  case object Import
      extends BundleOperations[Option[Merge.Imported.DryRun], Merge.Imported]
      with Requires[Permission.SettingsWrite]
  case object Instance extends BundleOperations[Unit, Bundle.Instance.Info] with Requires[Permission.SettingsRead]
  case object Label
      extends BundleOperations[Bundle.Label.Change, Bundle.Instance.Info]
      with Requires[Permission.SettingsWrite]

  def operations: Vector[Catalogue.Declared[BundleOperations, ?, ?]] =
    val exported: Catalogue.Declared[BundleOperations, ?, ?] = declare(Export)
    val staged: Catalogue.Declared[BundleOperations, ?, ?] = declare(Stage)
    val downloaded: Catalogue.Declared[BundleOperations, ?, ?] = declare(Download)
    val verified: Catalogue.Declared[BundleOperations, ?, ?] = declare(Verify)
    val uploaded: Catalogue.Declared[BundleOperations, ?, ?] = declare(Upload)
    val instance: Catalogue.Declared[BundleOperations, ?, ?] = declare(Instance)
    val label: Catalogue.Declared[BundleOperations, ?, ?] = declare(Label)
    val imported: Catalogue.Declared[BundleOperations, ?, ?] = declare(Import)
    Vector(exported, staged, downloaded, verified, uploaded, instance, label, imported)

  private def surfaces: Surfaces = Surfaces.Only(
    NonEmptyVector.of(Surface.Rest, Surface.Cli),
    Rationale("bundle files and instance labels are human operations; master exposes no bundle MCP tool")
  )

  override def words[I, O](declared: BundleOperations[I, O]): Vector[Command.Word] = declared match
    case Export   => Vector(Command.Word("bundle"), Command.Word("export"))
    case Stage    => Vector(Command.Word("bundle"), Command.Word("stage"))
    case Download => Vector(Command.Word("bundle"), Command.Word("download"))
    case Verify   => Vector(Command.Word("bundle"), Command.Word("verify"))
    case Upload   => Vector(Command.Word("bundle"), Command.Word("upload"))
    case Import   => Vector(Command.Word("bundle"), Command.Word("import"))
    case Instance => Vector(Command.Word("bundle"), Command.Word("instance"))
    case Label    => Vector(Command.Word("bundle"), Command.Word("instance"), Command.Word("set"))

  override def projection[I, O](declared: BundleOperations[I, O]): Option[Projection] = declared match
    case Export =>
      Some(
        Projection(
          transfer = Some(Projection.Transfer(Command.Parameter.Name("output"), Vector.empty, Vector.empty, None)),
          confirmation = None,
          job = None
        )
      )
    case Stage =>
      Some(
        Projection(
          transfer = Some(
            Projection.Transfer(
              Command.Parameter.Name("output"),
              words(Download),
              Vector(Command.Parameter.Name("sha256")),
              None
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Download =>
      Some(
        Projection(
          transfer = Some(Projection.Transfer(Command.Parameter.Name("output"), Vector.empty, Vector.empty, None)),
          confirmation = None,
          job = None
        )
      )
    case Verify =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("file")),
          verdict = Some(Vector(Command.Parameter.Name("ok"))),
          confirmation = None,
          job = None
        )
      )
    case Upload => Some(Projection(argument = Some(Command.Parameter.Name("file")), confirmation = None, job = None))
    case Import =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("file")),
          switches = Vector(Command.Parameter.Name("dryRun")),
          verdict = Some(Vector(Command.Parameter.Name("ok"))),
          confirmation = None,
          job = None
        )
      )
    case Label =>
      Some(
        Projection(
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("label"),
              Vector(Command.Parameter.Name("label")),
              Projection.Encoding.Text
            ),
            Projection.Field(
              Command.Parameter.Name("expected"),
              Vector(Command.Parameter.Name("expected")),
              Projection.Encoding.Text
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Instance => None

  def markdown[I, O](declared: BundleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Export   => Markdown("The bundle was streamed.")
    case Stage    => Bundle.exported(answer)
    case Download => Bundle.exported(answer)
    case Verify   => Bundle.verified(answer)
    case Upload   => Bundle.uploaded(answer)
    case Import   => MergeMarkdown.imported(answer)
    case Instance => Bundle.instance(answer)
    case Label    => Bundle.instance(answer)

  override def received[I, O](declared: BundleOperations[I, O], answer: O): Option[Markdown] = declared match
    case Verify                                       => Some(Bundle.verified(answer))
    case Upload                                       => Some(Bundle.uploaded(answer))
    case Import                                       => Some(MergeMarkdown.imported(answer))
    case Export | Stage | Download | Instance | Label => None

  private def binary: Input[Unit] = Input.empty.uploaded

  def operation[I, O](declared: BundleOperations[I, O]): Operation[I, O] = declared match
    case Import =>
      Operation(
        Operation.Id("bundle_import_file"),
        Operation.Summary("import a streamed bundle, or preview it with dryRun"),
        surfaces,
        Exchange.post(
          Input.query(query[Option[Merge.Imported.DryRun]]("dryRun")).uploaded.at("api", "bundle", "import"),
          Output.body(Operation.json[Merge.Imported])
        )
      )
    case Export =>
      Operation(
        Operation.Id("bundle_export"),
        Operation.Summary("stream a consistent bundle export as it is written, from the first byte"),
        surfaces,
        Exchange.post(
          Input.query(query[Option[Bundle.Time]]("since")).at("api", "bundle"),
          Output.empty.streamed(_ =>
            Output.Download(
              contentType = "application/gzip",
              disposition = "attachment; filename=\"bundle.hmx\"",
              None
            )
          )
        )
      )
    case Stage =>
      Operation(
        Operation.Id("bundle_stage"),
        Operation.Summary("stage a consistent bundle export on the server, kept by its digest for a download"),
        surfaces,
        Exchange.post(
          Input.query(query[Option[Bundle.Time]]("since")).at("api", "bundle", "stage"),
          Output.body(Operation.json[Bundle.Export])
        )
      )
    case Download =>
      Operation(
        Operation.Id("bundle_download"),
        Operation.Summary("download a staged bundle"),
        surfaces,
        Exchange.get(
          Input.capture(path[Bundle.Digest]("sha256")).at("api", "bundles"),
          Output
            .body(Operation.json[Bundle.Export])
            .streamed(result =>
              Output.Download(
                contentType = "application/gzip",
                disposition = s"attachment; filename=\"${result.sha256.shown}.hmx\"",
                Some(Output.Download.Bytes.lift.carried(result.bytes))
              )
            )
        )
      )
    case Verify =>
      Operation(
        Operation.Id("bundle_verify"),
        Operation.Summary("verify a bundle without keeping it"),
        surfaces,
        Exchange.post(binary.at("api", "bundle", "verify"), Output.body(Operation.json[Bundle.Verified]))
      )
    case Upload =>
      Operation(
        Operation.Id("bundle_upload"),
        Operation.Summary("verify and keep a content-addressed bundle"),
        surfaces,
        Exchange.post(binary.at("api", "bundle", "upload"), Output.body(Operation.json[Bundle.Upload]))
      )
    case Instance =>
      Operation(
        Operation.Id("bundle_instance"),
        Operation.Summary("read the instance identity and label"),
        surfaces,
        Exchange.get(Input.empty.at("api", "instance"), Output.body(Operation.json[Bundle.Instance.Info]))
      )
    case Label =>
      Operation(
        Operation.Id("bundle_instance_label"),
        Operation.Summary("set or clear the instance label with a comparison"),
        surfaces,
        Exchange.put(
          Input.body(Operation.json[Bundle.Label.Change]).at("api", "instance"),
          Output.body(Operation.json[Bundle.Instance.Info])
        )
      )
