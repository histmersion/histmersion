package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.yaml.{Document, Yaml}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.{Locale, UUID}

import scala.util.Try

final class YamlResolution extends Resolution.File:
  import YamlResolution.Text

  def parse(text: Resolution.Text): Either[Problems, Resolution] =
    Document
      .read(text)
      .left
      .map(_ => NonEmptyVector.one(Resolution.Refused.Malformed(PlanQuestions.Text("the file"))))
      .flatMap { top =>
        val errors = Vector.newBuilder[Problem]
        def malformed(field: String): Unit =
          val _ = errors.addOne(Resolution.Refused.Malformed(PlanQuestions.Text.read(field)))
        def unknown(document: Document, allowed: Set[String], prefix: String): Unit =
          document.keys.foreach { key =>
            val name = Text.key(key)
            if !allowed(name) then
              val _ = errors.addOne(Resolution.Refused.Unknown(PlanQuestions.Text.read(prefix + name)))
          }
        def mapping(key: Yaml.Key): Option[Document] =
          val value = top.mapping(key)
          if value.isEmpty && top.present(key) then malformed(Text.key(key))
          value
        def scalar(document: Document, key: Yaml.Key, field: String): Option[String] =
          val value = document.get[Document.Scalar](key).map(Text.scalar)
          if value.isEmpty && document.present(key) then malformed(field)
          value
        unknown(top, Set("bundle", "plan", "policy", "resolve", "texts"), "")
        val bundle = scalar(top, Yaml.Key("bundle"), "bundle").flatMap { value =>
          Try(UUID.fromString(value.trim)).toOption match
            case Some(uuid) => Some(Id.of[Bundle](uuid))
            case None       => malformed("bundle"); None
        }
        val editions = mapping(Yaml.Key("policy")).flatMap { policy =>
          unknown(policy, Set("editions"), "policy.")
          scalar(policy, Yaml.Key("editions"), "policy.editions").flatMap { value =>
            value.trim.toLowerCase(Locale.ROOT) match
              case "merge"    => Some(PlanQuestions.Editions.Merge)
              case "separate" => Some(PlanQuestions.Editions.Separate)
              case _          => malformed("policy.editions"); None
          }
        }
        val texts = mapping(Yaml.Key("texts")).toVector.flatMap { document =>
          document.keys.flatMap { key =>
            scalar(document, key, "texts." + Text.key(key)).map { value =>
              PlanQuestions.Id.lift.carried(PlanQuestions.Text.read(Text.key(key).trim)) ->
                Diff3.Text.lift.carried(PlanQuestions.Text.read(value))
            }
          }
        }.toMap
        val supplied = mapping(Yaml.Key("resolve")).toVector
          .flatMap { document =>
            document.keys.flatMap { key =>
              scalar(document, key, "resolve." + Text.key(key)).map(_.trim).filter(_.nonEmpty).map { value =>
                PlanQuestions.Id.lift.carried(PlanQuestions.Text.read(Text.key(key).trim)) -> value
              }
            }
          }
        val answers = supplied
          .flatMap { (issue, value) =>
            PlanQuestions.Choice.read(PlanQuestions.Text.read(value)) match
              case Left(problems) =>
                val _ = errors.addAll(problems.toVector)
                None
              case Right(choice) => Some(PlanQuestions.Answer(issue, choice, texts.get(issue)))
          }
          .sortBy(_.issue)
        val decided = supplied.map(_._1).toSet
        texts.keys.toVector.sorted.filterNot(decided).foreach { issue =>
          val _ = errors.addOne(Resolution.Refused.MissingDecision(issue))
        }
        NonEmptyVector.from(errors.result()) match
          case Some(problems) => Left(problems)
          case None           => Right(Resolution(answers, editions, bundle))
      }

object YamlResolution:
  private object Text extends Newtype[String, Pure]:
    def key(value: Yaml.Key): String = unwrap(lift.carried(value))
    def scalar(value: Document.Scalar): String = unwrap(lift.carried(value))
