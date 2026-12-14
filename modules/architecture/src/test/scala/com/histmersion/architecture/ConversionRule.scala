package com.histmersion
package architecture

import arch4s.core.{DepKind, MemberKind}
import arch4s.lang.{ArchRule, EvaluationResult, Violation}

object ConversionRule:
  def chimney(layers: Map[String, String]): ArchRule =
    val description = "[M-ARCH-CONVERSION] detectable mappings between layers use Chimney"
    ArchRule(
      description,
      model =>
        val records = model.types.filter(_.isCaseClass).map(_.name).toSet
        val mappings = model.types.flatMap { origin =>
          origin.members.flatMap { member =>
            val method = member.kind match
              case MemberKind.Method | MemberKind.Extension => true
              case _                                        => false
            val inputLayer = member.parameterTypes match
              case List(input) if records.contains(input) => layers.get(input)
              case _                                      => None
            val returned = member.returnType.filter(records.contains)
            returned
              .filter(target => method && layers.get(target).exists(layer => inputLayer.exists(_ != layer)))
              .map(target => (origin, member, target))
          }
        }
        val violations = mappings.flatMap { (origin, member, target) =>
          val dependencies = origin.dependencies.filter(_.originMember.contains(member.name))
          val derived = dependencies.exists(_.target.fullName.startsWith("io.scalaland.chimney."))
          dependencies
            .filter { dependency =>
              val construction = dependency.kind match
                case DepKind.Instantiation => true
                case _                     => false
              construction && !derived && dependency.target.fullName == target
            }
            .map { dependency =>
              Violation(
                s"${origin.name}.${member.name} constructs $target across layers without Chimney",
                dependency.pos
              )
            }
        }
        EvaluationResult(description, violations, mappings.size)
    )
