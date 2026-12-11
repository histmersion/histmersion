SET session_replication_role = replica;



SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;


INSERT INTO public.goals (slug, title, status, notes, tags, regions, period, parent_slug, created_at, updated_at, uid, origin, plan, budget_usd, plan_approved_at, creator) VALUES ('zzrev-goal', 'Zz review goal', 'compiled', NULL, '{}', '{}', NULL, NULL, '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01', '01a2676c-3cb7-79d0-b914-c7fe12f56f42', '01a2676c-2c73-756c-9b70-df8a75775aaf', NULL, NULL, NULL, '{"kind": "unknown"}');



INSERT INTO public.agent_managers (id, kind, goal_slug, state, pause_runs, config, cursor, status_note, cron, next_tick_at, created_at, updated_at, creator) VALUES ('review', 'review', NULL, 'active', false, '{}', '{}', NULL, NULL, NULL, '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01', '{"kind": "unknown"}');



INSERT INTO public.jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item, detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens, warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id, manager_item, heartbeat_at, trace_id, creator) VALUES ('zzrev-run-a', 'agent', NULL, 'done', NULL, NULL, NULL, '2026-10-01 12:00:00+02', '2026-12-12 00:24:36.399923+01', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '{}', '{}', NULL, NULL, NULL, NULL, NULL, false, NULL, NULL, NULL, '01a2676c-3cb0-7164-9e38-58dcdd3e2ff2', '{"kind": "unknown"}');
INSERT INTO public.jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item, detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens, warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id, manager_item, heartbeat_at, trace_id, creator) VALUES ('zzrev-run-b', 'agent', NULL, 'running', NULL, NULL, NULL, '2026-10-02 12:00:00+02', '2026-12-12 00:24:36.399923+01', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '{}', '{}', NULL, NULL, NULL, NULL, NULL, false, NULL, NULL, NULL, '01a2676c-3cb0-7164-9e38-58dcdd3e2ff2', '{"kind": "unknown"}');



INSERT INTO public.agent_steps (job_id, seq, attempt, name, kind, status, output, prompt_hash, model, tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error, started_at, finished_at, actual_model, would_write, first_call_tokens, turns) VALUES ('zzrev-run-b', 1, 1, 'ledger', 'code', 'done', NULL, NULL, NULL, 0, 0, 0, 0, 0.000000, NULL, '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01', NULL, NULL, NULL, NULL);
INSERT INTO public.agent_steps (job_id, seq, attempt, name, kind, status, output, prompt_hash, model, tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error, started_at, finished_at, actual_model, would_write, first_call_tokens, turns) VALUES ('zzrev-run-b', 2, 1, 'snapshot-1', 'code', 'done', NULL, NULL, NULL, 0, 0, 0, 0, 0.000000, NULL, '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01', NULL, NULL, NULL, NULL);
INSERT INTO public.agent_steps (job_id, seq, attempt, name, kind, status, output, prompt_hash, model, tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error, started_at, finished_at, actual_model, would_write, first_call_tokens, turns) VALUES ('zzrev-run-b', 3, 1, 'snapshot-2', 'code', 'done', NULL, NULL, NULL, 0, 0, 0, 0, 0.000000, NULL, '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01', NULL, NULL, NULL, NULL);






INSERT INTO public.approvals (id, job_id, kind, citekey, status, current_status, edge_kind, target, proposal, state, note, result, created_at, decided_at, subject, seq, creator) VALUES (1, NULL, 'article-filter', NULL, NULL, NULL, NULL, NULL, '{}', 'open', NULL, NULL, '2026-12-12 00:24:36.399923+01', NULL, 'zzrev-running', NULL, '{"kind": "unknown"}');



INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zzrev-running', 'Zz zzrev-running', 'concept', '# Zz zzrev-running

Text.', 'Text.', '{}', NULL, '{}', '2026-12-12 00:24:36.213414+01', '01a2676c-3bf7-7d95-9292-8aaa46c2b499', '01a2676c-2c73-756c-9b70-df8a75775aaf', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:36.210107+01');
INSERT INTO public.articles (slug, title, kind, body, summary, tags, period, regions, updated_at, uid, origin, coverage_filter, coverage_reasons, creator, created_at) VALUES ('zzrev-fresh', 'Zz zzrev-fresh', 'concept', '# Zz zzrev-fresh

Text.', 'Text.', '{}', NULL, '{}', '2026-12-12 00:24:36.358371+01', '01a2676c-3c87-7867-8287-1765839a9dad', '01a2676c-2c73-756c-9b70-df8a75775aaf', NULL, '{}', '{"kind": "unattributed", "surface": "rest"}', '2026-12-12 00:24:36.358094+01');



























INSERT INTO public.goal_links (goal_slug, kind, ref, note, created_at, creator) VALUES ('zzrev-goal', 'article', 'zzrev-running', NULL, '2026-12-12 00:24:36.399923+01', '{"kind": "unknown"}');



INSERT INTO public.manager_items (id, manager_id, kind, target, status, priority, attempts, failures, run_id, evaluated_run, not_before, hold, state, outcome, origin, created_at, updated_at) VALUES (1, 'review', 'article-review', 'zzrev-running', 'active', 0, 2, 0, 'zzrev-run-b', NULL, NULL, NULL, '{}', NULL, 'person', '2026-12-12 00:24:36.399923+01', '2026-12-12 00:24:36.399923+01');



INSERT INTO public.review_ledgers (slug, ledger, updated_at, creator, created_at) VALUES ('zzrev-running', '{"slug": "zzrev-running", "task": null, "entries": [{"run": "zzrev-run-a", "round": 1, "closed": {"by": "fixer", "run": "zzrev-run-a", "note": "the record supports the sentence", "quote": "", "round": 1, "citekey": null}, "status": "rejected", "claimed": false, "finding": {"id": "R1", "fix": "", "kind": "undefined-term", "pair": null, "quote": "", "where": "Background", "problem": "a decorative citation", "evidence": [], "reviewer": "rules", "severity": "major", "escalated": false}, "deferred": null, "notFixed": null, "reopened": 0, "notFixedCount": 0}, {"run": "zzrev-run-a", "round": 1, "closed": {"by": "cold-reader", "run": "zzrev-run-a", "note": "", "quote": "", "round": 2, "citekey": null}, "status": "fixed", "claimed": false, "finding": {"id": "C1", "fix": "", "kind": "undefined-term", "pair": null, "quote": "", "where": "Background", "problem": "term not defined", "evidence": [], "reviewer": "cold-reader", "severity": "minor", "escalated": false}, "deferred": null, "notFixed": null, "reopened": 0, "notFixedCount": 0}, {"run": "zzrev-run-b", "round": 1, "closed": null, "status": "open", "claimed": false, "finding": {"id": "S1", "fix": "", "kind": "undefined-term", "pair": null, "quote": "", "where": "Background", "problem": "a critique is missing", "evidence": [], "reviewer": "skeptic", "severity": "major", "escalated": false}, "deferred": null, "notFixed": null, "reopened": 0, "notFixedCount": 0}], "lessons": []}', '2026-12-12 00:24:36.395333+01', '{"kind": "manual", "surface": "internal"}', '2026-12-12 00:24:36.395333+01');


















SELECT pg_catalog.setval('public.approvals_id_seq', 1, true);



SELECT pg_catalog.setval('public.article_versions_id_seq', 1, false);



SELECT pg_catalog.setval('public.manager_items_id_seq', 1, true);




