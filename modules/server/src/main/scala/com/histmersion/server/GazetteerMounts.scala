package com.histmersion.server

import com.histmersion.config.catalogue.PlacesConfig
import com.histmersion.domain.catalogue.gazetteer.{Gazetteer, StorageGazetteerFiles}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.data.storage.StorageReports
import com.histmersion.util.http.Http
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import com.histmersion.util.settings.Setting
import com.histmersion.util.storage.{Files, Key, Location, Root}
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory

object GazetteerMounts:
  final case class Roots(extracts: Root, drop: Root, seed: Root) derives CanEqual:
    def targets(data: Root): Vector[StorageReports.Target] =
      val folder = data / Key("gazetteer")
      Vector(StorageReports.Target(Location.GazetteerExtracts, extracts)) ++
        Option.when(folder != extracts)(StorageReports.Target(Location.GazetteerFolder, folder)) ++
        Vector(StorageReports.Target(Location.GazetteerDrop, drop))

  def cacheHome(environment: Map[String, String], userHome: String): String =
    environment.get("XDG_CACHE_HOME").filter(_.nonEmpty).getOrElse(s"$userHome/.cache")

  def roots(
      environment: Map[String, String],
      userHome: String,
      dataDir: String,
      placesConf: PlacesConfig
  ): Either[Problems, Roots] =
    val extractsDir =
      if placesConf.sources.dir.shown.isEmpty then s"${cacheHome(environment, userHome)}/histmersion/gazetteer"
      else placesConf.sources.dir.shown
    val lpfDir =
      if placesConf.sources.lpfDir.shown.isEmpty then s"$dataDir/gazetteer/lpf" else placesConf.sources.lpfDir.shown
    (
      rootOf(text = extractsDir, key = "histmersion.places.sources.dir"),
      rootOf(text = lpfDir, key = "histmersion.places.sources.lpf-dir"),
      rootOf(text = placesConf.seedDir.shown, key = "histmersion.places.seed-dir")
    ) match
      case (Right(extracts), Right(drop), Right(seed)) => Right(Roots(extracts = extracts, drop = drop, seed = seed))
      case (Left(problems), _, _)                      => Left(problems)
      case (_, Left(problems), _)                      => Left(problems)
      case (_, _, Left(problems))                      => Left(problems)

  def of(
      environment: Map[String, String],
      userHome: String,
      dataRoot: Root,
      dataDir: String,
      placesConf: PlacesConfig
  )(using Http^): Either[Problems, Gazetteer.Files] =
    (
      roots(environment, userHome = userHome, dataDir = dataDir, placesConf),
      Files.mount(Location.GazetteerFolder, dataRoot)
    ) match
      case (Right(found), Right(folder)) =>
        (
          Files.mount(Location.GazetteerExtracts, found.extracts),
          Files.mount(Location.GazetteerDrop, found.drop),
          Files.mount(Location.GazetteerSeed, found.seed)
        ) match
          case (Right(extracts), Right(drop), Right(seed)) =>
            Right(
              StorageGazetteerFiles(
                manifestKey = Gazetteer.Files.Name.lift.carried(placesConf.sources.manifest),
                folder = folder,
                extracts = extracts,
                drop = drop,
                seed = seed,
                http = summon[Http],
                grants = Grants.none
              )
            )
          case (Left(problems), _, _) => Left(problems)
          case (_, Left(problems), _) => Left(problems)
          case (_, _, Left(problems)) => Left(problems)
      case (Left(problems), _) => Left(problems)
      case (_, Left(problems)) => Left(problems)

  private def rootOf(text: String, key: String): Either[Problems, Root] =
    ConfigReader[Root]
      .from(ConfigValueFactory.fromAnyRef(text))
      .left
      .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key.lift.carried(ServerText.lifted(key)))))
