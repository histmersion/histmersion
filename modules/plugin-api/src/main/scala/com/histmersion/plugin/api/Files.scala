package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The folders a plugin's manifest grants (`roots` in `META-INF/histmersion/grants/<id>.conf`), each named by the
  * settings key that holds its directory. A path is relative to its root, `/`-separated, with no `.` or `..` segment
  * and no leading `/`; anything else is `Invalid("path")`. A root the manifest does not name is `Broken(Ungranted)`,
  * and one whose setting is unset is `Invalid` naming the key. Calls block the calling thread.
  */
trait Files extends SharedCapability:
  /** The whole file; a path that names nothing is `NotFound`, a folder `Invalid("path")`. */
  def read(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Files.Content]

  def readable(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Unit]

  /** Replaces the file at once (written beside it, then moved), creating the folders above it. */
  def write(root: Files.Root, path: Files.Path, content: Files.Content): Either[Plugin.Failure, Unit]

  /** The entries directly inside a folder, as paths from the root, sorted; a folder that does not exist is empty. */
  def list(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Vector[Files.Path]]

  def staged[A](root: Files.Root, name: Files.Path, content: Files.Content)(
      use: Files.Staged => Either[Plugin.Failure, A]
  ): Either[Plugin.Failure, A]

object Files:
  /** The settings key of a granted root, as the manifest names it: `library-path`. */
  type Root = Root.T
  object Root extends Plugin.Value[String]

  /** A path below a root; the empty path is the root itself. */
  type Path = Path.T
  object Path extends Plugin.Value[String]

  type Content = Content.T
  object Content extends Plugin.Value[IArray[Byte]]

  type Staged = Staged.T
  object Staged extends Plugin.Value[String]
