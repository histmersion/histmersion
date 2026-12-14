package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaFound(
    uses: Vector[MediaUse],
    asked: Vector[MediaTarget.Id],
    unanswered: Set[MediaTarget.Id] = Set.empty,
    read: MediaFound.Read = MediaFound.Read(0),
    failed: Vector[MediaFound.Failed] = Vector.empty,
    notTaken: Vector[MediaFound.NotTaken] = Vector.empty,
    categories: Vector[(MediaFound.Category.Target, MediaFound.Category.Name)] = Vector.empty
) derives CanEqual

object MediaFound:
  type Read = Read.T
  object Read extends Plugin.Value[Int]
  type NotTaken = NotTaken.T
  object NotTaken extends Plugin.Value[String]

  final case class Failed(about: Failed.About, problem: Plugin.Failure) derives CanEqual

  object Failed:
    type About = About.T
    object About extends Plugin.Value[String]

  object Category:
    type Target = Target.T
    object Target extends Plugin.Value[String]
    type Name = Name.T
    object Name extends Plugin.Value[String]
