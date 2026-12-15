package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Projection}
import kernel.boundary.cli.NewtypeCli.spelled

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final class ActionProjection(listing: Command.Listing):
  def projected(original: Invocation, prepared: Invocation): Either[String, Invocation] =
    original.command.projection.flatMap(_.action) match
      case None      => Right(prepared)
      case Some(job) =>
        for
          body <- Fields.decoded(prepared.body.getOrElse("{}"))
          fields <- body.asObject.toRight("the body must be a JSON object")
          explicit = original.query.collectFirst { case (name, value) if name == job.apply.spelled => value == "true" }
          preview <- fields(job.preview.spelled).fold[Either[String, Option[Boolean]]](Right(None))(value =>
            value.asBoolean.map(value => Some(value)).toRight(s"${job.preview.spelled} must be true or false")
          )
          apply = explicit.orElse(preview.map(!_)).getOrElse(job.mode == Projection.Action.Mode.Apply)
          requested = original.query
            .collectFirst { case (name, value) if name == job.follow.spelled => value == "true" }
          single = job.single.exists(name => fields(name.spelled).flatMap(_.asString).exists(_.trim.nonEmpty))
          asynchronous = apply && (!single || requested.contains(true))
          follow = requested.getOrElse(asynchronous && job.following == Projection.Action.Following.Automatic)
          _ <- Either.cond(!follow || apply, (), s"--${job.follow.spelled} needs an applied job")
          destination <-
            if !asynchronous then Right(prepared.command)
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
