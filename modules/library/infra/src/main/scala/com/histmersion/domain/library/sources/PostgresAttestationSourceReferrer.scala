package com.histmersion
package domain.library.sources

import domain.catalogue.evidence.Attestation
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

import java.util.regex.{Matcher, Pattern}

final class PostgresAttestationSourceReferrer extends Source.Referrer:
  def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
      WriteTx
  ): Either[Problems, Source.Referrer.Renamed] =
    val from = Citekey.rawOf(rename.from)
    val to = Citekey.rawOf(rename.to)
    val prefix = from + "#"
    val cut = prefix.length
    val findings =
      sql"""UPDATE attestations SET target_id = ${rename.to}::text || substr(target_id, $cut)
            WHERE target_type = ${Attestation.TargetType.Finding.wire} AND left(target_id, $cut) = $prefix""".update.written
    for rows <-
        sql"""SELECT id, target_type, target_id FROM attestations
              WHERE target_type IN (${Attestation.TargetType.Edge.wire}, ${Attestation.TargetType.EventDating.wire})
                AND strpos(target_id, ${rename.from}::text) > 0
              ORDER BY id"""
          .query[(Long, Attestation.TargetType.Raw, String)]
          .rows
    yield
      val embedding = rows
        .map { case (id, targetType, target) =>
          val next = PostgresAttestationSourceReferrer.replaceToken(text = target, from = from, to = to)
          (id, targetType, next, target)
        }
        .collect {
          case (id, _, next, was) if next != was =>
            sql"UPDATE attestations SET target_id = $next WHERE id = $id".update.written
        }
        .sum
      Source.Referrer.Renamed(
        columns = Vector(
          Source.Referrer.Column(
            table = Source.Referrer.Table("attestations.target_id (finding)"),
            rows = Rename.Count.of(findings)
          ),
          Source.Referrer.Column(
            table = Source.Referrer.Table("attestations.target_id (edge, event_dating)"),
            rows = Rename.Count.of(embedding)
          )
        ).filter(_.rows != Rename.Count.zero),
        texts = Vector.empty
      )

  def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
      ReadTx
  ): Either[Problems, Deletion.Report] =
    val ck = source.citekey
    for
      own <- sql"SELECT count(*)::int FROM attestations WHERE citekey = $ck".query[Int].rows.map(_.sum)
      lost <- losing(source)
    yield Deletion.Report.counted(
      Vector(
        Deletion.Count(part = Deletion.Part.Attestations, rows = Deletion.Rows.of(own)),
        Deletion.Count(part = Deletion.Part.AttestationsOf, rows = Deletion.Rows.of(lost.size))
      )
    )

  def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
    losing(source).map { lost =>
      lost.foreach(id => sql"DELETE FROM attestations WHERE id = $id".update.written)
    }

  private def losing(source: Source)(using
      ReadTx
  ): Either[Problems, Vector[Long]] =
    val ck = source.citekey
    sql"""SELECT id, target_type, target_id FROM attestations
          WHERE citekey <> $ck AND target_type IN (${Attestation.TargetType.Finding.wire}, ${Attestation.TargetType.Edge.wire}, ${Attestation.TargetType.EventDating.wire})
            AND strpos(target_id, $ck::text) > 0
          ORDER BY id"""
      .query[(Long, Attestation.TargetType.Raw, String)]
      .rows
      .map(_.collect { case (id, targetType, targetId) =>
        for
          known <- Attestation.TargetType.parse(targetType)
          if PostgresAttestationSourceReferrer.goes(known, targetId, Citekey.rawOf(ck))
        yield id
      }.flatten)

object PostgresAttestationSourceReferrer:
  private[sources] def replaceToken(text: String, from: String, to: String): String =
    val token = s"(?<![a-z0-9_.-])${Pattern.quote(from)}(?![a-z0-9_.-])".r
    token.replaceAllIn(text, Matcher.quoteReplacement(to))

  private[sources] def goes(targetType: Attestation.TargetType, targetId: String, citekey: String): Boolean =
    targetType match
      case Attestation.TargetType.Finding     => targetId.startsWith(citekey + "#")
      case Attestation.TargetType.Edge        => targetId.split('|').headOption.contains(citekey)
      case Attestation.TargetType.EventDating =>
        replaceToken(text = targetId, from = citekey, to = "\u0000") != targetId
      case Attestation.TargetType.Event | Attestation.TargetType.Place => false
