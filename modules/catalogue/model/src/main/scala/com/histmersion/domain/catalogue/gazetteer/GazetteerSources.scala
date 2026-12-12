package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.domain.catalogue.gazetteer.Gazetteer.{Extract, Kind, SourceInfo}
import com.histmersion.domain.kernel.problem.Problems
import hearth.kindlings.optics.syntax.*
import java.util.Locale

object GazetteerSources:
  def list(
      files: Gazetteer.Files,
      stored: Vector[GazetteerService.StoredSource]
  ): Either[Problems, Vector[SourceInfo]] =
    for
      manifest <- files.manifest
      lpf <- files.dropFiles
    yield
      val storedByKey = stored.map(r => Gazetteer.SourceInfo.Key.rawOf(r.key) -> r).toMap
      def withStored(info: SourceInfo): SourceInfo =
        storedByKey.get(SourceInfo.Key.rawOf(info.key)).fold(info) { row =>
          info
            .modify(_.importedVersion)
            .setTo(Some(row.version))
            .modify(_.importedAt)
            .setTo(Some(row.importedAt))
            .modify(_.places)
            .setTo(Some(SourceInfo.Places.lifted(Gazetteer.Count.rawOf(row.places).toInt)))
            .modify(_.names)
            .setTo(Some(SourceInfo.Names.lifted(Gazetteer.Count.rawOf(row.names).toInt)))
            .modify(_.links)
            .setTo(Some(SourceInfo.Links.lifted(Gazetteer.Count.rawOf(row.links).toInt)))
            .modify(_.licence)
            .setTo(info.licence.orElse(row.licence))
            .modify(_.citation)
            .setTo(info.citation.orElse(row.citation))
            .modify(_.periodStart)
            .setTo(row.periodStart)
            .modify(_.periodEnd)
            .setTo(row.periodEnd)
        }
      val pinned = manifest.extracts.toList.flatMap { x =>
        Kind.parse(Kind.Wire.lifted(Extract.Name.rawOf(x.name))).filter(_ != Kind.Lpf).map { k =>
          val built = Extract.File.rawOf(x.file).trim.nonEmpty && Extract.Sha256.rawOf(x.sha256).trim.nonEmpty
          val at = Option.when(built)(files.extractAt(x.file)).flatten
          SourceInfo(
            Gazetteer.sourceKey(k),
            k,
            SourceInfo.Title.lifted(Extract.Title.rawOf(x.title)),
            Option.when(built)(
              SourceInfo.File.lifted(Gazetteer.Files.Where.rawOf(at.getOrElse(files.extractExpectedWhere(x.file))))
            ),
            (if at.isDefined then SourceInfo.Present.Present else SourceInfo.Present.Absent),
            Option.when(built)(SourceInfo.PinnedVersion.lifted(Extract.Version.rawOf(x.version))),
            licence = Some(SourceInfo.Licence.lifted(Extract.Licence.rawOf(x.licence))),
            citation = x.attribution.map(a => SourceInfo.Citation.lifted(Extract.Attribution.rawOf(a)))
          )
        }
      }
      val lpfInfos = lpf
        .filterNot(f => Gazetteer.Files.Name.rawOf(f.name).toLowerCase(Locale.ROOT).endsWith(".meta.json"))
        .map { f =>
          val key = Gazetteer.sourceKey(
            Kind.Lpf,
            Some(Gazetteer.datasetSlug(SourceInfo.File.lifted(Gazetteer.Files.Name.rawOf(f.name))))
          )
          SourceInfo(
            key,
            Kind.Lpf,
            SourceInfo.Title.lifted(Gazetteer.Files.Name.rawOf(f.name)),
            Some(SourceInfo.File.lifted(Gazetteer.Files.Where.rawOf(f.where))),
            SourceInfo.Present.Present,
            None
          )
        }
      val onDisk = (pinned ++ lpfInfos).map(info => SourceInfo.Key.rawOf(info.key)).toSet
      val gone = stored.toList
        .sortBy(r => Gazetteer.SourceInfo.Key.rawOf(r.key))
        .filterNot(r => onDisk.contains(SourceInfo.Key.rawOf(r.key)))
        .map { r =>
          SourceInfo(
            r.key,
            r.kind,
            r.title,
            Some(r.file),
            SourceInfo.Present.Absent,
            None
          )
        }
      (pinned ++ lpfInfos ++ gone).toVector.map(withStored)
