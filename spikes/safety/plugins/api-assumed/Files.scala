package com.histmersion.plugin.api

import scala.caps.SharedCapability

trait Files extends SharedCapability:
  def read(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Files.Content]

  def write(root: Files.Root, path: Files.Path, content: Files.Content): Either[Plugin.Failure, Unit]

  def list(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Vector[Files.Path]]

@scala.caps.assumeSafe
object Files:
  type Root = Root.T
  object Root extends Plugin.Value[String]

  type Path = Path.T
  object Path extends Plugin.Value[String]

  type Content = Content.T
  object Content extends Plugin.Value[IArray[Byte]]
