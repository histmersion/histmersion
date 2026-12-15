package com.histmersion
package cli.kernel

import api.kernel.operation.Command
import kernel.boundary.cli.NewtypeCli.spelled

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final class ActionProjection(listing: Command.Listing):
  def projected(original: Invocation, prepared: Invocation): Either[String, Invocation] =
    original.command.projection.flatMap(_.action) match
      case None      => Right(prepared)
      case Some(job) =>
        val apply = original.query.contains(job.apply.spelled -> "true")
        val follow = original.query.contains(job.follow.spelled -> "true")
        for
          _ <- Either.cond(!follow || apply, (), s"--${job.follow.spelled} needs --${job.apply.spelled}")
          destination <-
            if !apply then Right(prepared.command)
            else
              listing.commands
                .find(_.words == job.target)
                .toRight(
                  s"the server has no command ${job.target.map(_.spelled).mkString(" ")}"
                )
          _ <- Either.cond(
            destination.permission == original.command.permission,
            (),
            "the job command requires a different permission"
          )
          body <- Fields.decoded(prepared.body.getOrElse("{}"))
          fields <- body.asObject.toRight("the body must be a JSON object")
          _ <- Either.cond(
            fields(job.preview.spelled).forall(_.asBoolean.contains(!apply)),
            (),
            s"${job.preview.spelled} conflicts with --${job.apply.spelled}"
          )
        yield
          val argument = original.command.projection.flatMap(_.argument).toVector.flatMap { name =>
            original.captures.headOption.map(value => name.spelled -> Json.fromString(value))
          }
          val replaced = argument.map(_._1).toSet + job.preview.spelled
          val result = Fields.objectOf(
            fields.fields.filterNot(pair => replaced(pair._1)) ++ argument :+
              (job.preview.spelled -> Json.fromBoolean(!apply))
          )
          Invocation(
            destination,
            Vector.empty,
            prepared.query,
            Some(writeToString(result)),
            prepared.output,
            if follow then Invocation.Following.Requested else Invocation.Following.Disabled
          )
