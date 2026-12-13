package com.histmersion
package domain.research.articles

import api.research.articles.ArticleOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class ArticlesHandlers(
    controllers: ArticlesControllers,
    lists: ListControllers,
    gets: GetControllers,
    coverage: CoverageControllers,
    formatting: FormattingControllers,
    puts: PutControllers,
    patches: PatchControllers,
    versions: VersionsControllers,
    renames: RenameControllers,
    deletes: DeleteControllers,
    reviews: ReviewControllers,
    drafts: DraftControllers,
    exports: ExportControllers,
    imports: ImportControllers,
    authorizer: Authorizer
) extends Handlers[ArticleOperations]:
  def answer[I, O](operation: ArticleOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case ArticleOperations.Slugs          => authorizer.lend(Grant.ResearchRead, principal)(controllers.slugs).flatten
      case ArticleOperations.SourceArticles =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.sourceArticles(input)).flatten
      case ArticleOperations.ListArticles =>
        authorizer.lend(Grant.ResearchRead, principal)(lists.list(input)).flatten
      case ArticleOperations.GetArticle =>
        authorizer.lend(Grant.ResearchRead, principal)(gets.get(input._1, input._2)).flatten
      case ArticleOperations.CoverageOf =>
        authorizer.lend(Grant.ResearchRead, principal)(coverage.coverage(input)).flatten
      case ArticleOperations.ExportArticle =>
        authorizer.lend(Grant.ResearchRead, principal)(exports.exported(input)).flatten
      case ArticleOperations.ImportArticle =>
        authorizer.lend(Grant.ResearchWrite, principal)(imports.imported(input)).flatten
      case ArticleOperations.NotePlacement =>
        authorizer.lend(Grant.ResearchWrite, principal)(imports.placement(input)).flatten
      case ArticleOperations.LintArticle =>
        authorizer.lend(Grant.ResearchRead, principal)(formatting.lint(input)).flatten
      case ArticleOperations.FixArticleFormat =>
        authorizer.lend(Grant.ResearchWrite, principal)(formatting.fix(input)).flatten
      case ArticleOperations.PutArticle =>
        authorizer.lend(Grant.ResearchWrite, principal)(puts.put(input._1, input._2, input._3)).flatten
      case ArticleOperations.PatchArticle =>
        authorizer.lend(Grant.ResearchWrite, principal)(patches.patch(input._1, input._2, input._3)).flatten
      case ArticleOperations.ArticleVersions =>
        authorizer.lend(Grant.ResearchRead, principal)(versions.versions(input)).flatten
      case ArticleOperations.ArticleVersion =>
        authorizer.lend(Grant.ResearchRead, principal)(versions.version(input._1, input._2)).flatten
      case ArticleOperations.RenameArticle =>
        authorizer.lend(Grant.ResearchWrite, principal)(renames.rename(input._1, input._2)).flatten
      case ArticleOperations.DeleteArticle =>
        authorizer.lend(Grant.ResearchWrite, principal)(deletes.delete(input)).flatten
      case ArticleOperations.ArticleReview =>
        authorizer.lend(Grant.ResearchRead, principal)(reviews.review(input)).flatten
      case ArticleOperations.CheckDraft =>
        authorizer.lend(Grant.ResearchRead, principal)(drafts.check(input._1, input._2)).flatten
