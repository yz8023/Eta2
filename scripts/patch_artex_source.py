#!/usr/bin/env python3
"""Apply a narrow Eta2 ARTEX fix for task/company scope in graph_overview."""

from __future__ import annotations

import argparse
from pathlib import Path

MARKER = (
    "\t\t\tm := map[string]any{}\n"
    "\t\t\tif !t.coverageDisabled {"
)
REPLACEMENT = (
    "\t\t\tm := map[string]any{}\n"
    "\t\t\tif scope, total, truncated := t.graphOverviewTaskScope(); len(scope) > 0 {\n"
    "\t\t\t\tm[\"scope\"] = scope\n"
    "\t\t\t\tm[\"scope_count\"] = total\n"
    "\t\t\t\tif truncated {\n"
    "\t\t\t\t\tm[\"scope_truncated\"] = true\n"
    "\t\t\t\t}\n"
    "\t\t\t}\n"
    "\t\t\tif !t.coverageDisabled {"
)
HELPERS = r'''

// graphOverviewTaskScope exposes the current task's scope and bounded company
// scope rules so the planner can see its authorized target boundary each round.
// Full lists remain available through the dedicated scope/company tools.
const (
	graphOverviewScopeRowsLimit    = 40
	graphOverviewCompanyExpandLimit = 8
	graphOverviewCompanyRulesLimit = 12
	graphOverviewScopeTextRunes    = 180
	graphOverviewTotalTextRunes    = 6000
)

func graphOverviewBoundScopeText(value string, remaining *int) (string, bool) {
	runeCount := utf8.RuneCountInString(value)
	limit := runeCount
	truncated := limit > graphOverviewScopeTextRunes
	if limit > graphOverviewScopeTextRunes {
		limit = graphOverviewScopeTextRunes
	}
	if limit > *remaining {
		limit = *remaining
		truncated = true
	}
	if limit < 0 {
		limit = 0
	}
	*remaining -= limit
	result := value
	if limit != runeCount {
		result = string([]rune(value)[:limit])
	}
	if truncated {
		result += "…"
	}
	return result, truncated
}

func graphOverviewCompanyRuleValue(rule db.ScopeRule) string {
	switch {
	case rule.Raw != "":
		return rule.Raw
	case rule.Domain != "":
		return rule.Domain
	case rule.Net != "":
		return rule.Net
	default:
		return rule.Value
	}
}

func (t *ToolSet) graphOverviewTaskScope() ([]map[string]any, int, bool) {
	if t.as == nil || t.taskID <= 0 {
		return nil, 0, false
	}
	rows, err := t.as.ListTaskScopeWithSources(t.taskID)
	if err != nil || len(rows) == 0 {
		return nil, 0, false
	}
	total := len(rows)
	truncated := total > graphOverviewScopeRowsLimit
	if truncated {
		rows = rows[:graphOverviewScopeRowsLimit]
	}
	out := make([]map[string]any, 0, len(rows))
	remainingTextRunes := graphOverviewTotalTextRunes
	companyScopeCache := make(map[int64][]db.ScopeRule)
	expandedCompanyIDs := make(map[int64]struct{})
	for _, row := range rows {
		item := map[string]any{
			"kind":   row.Kind,
			"source": row.Source,
		}
		switch {
		case row.Domain != "":
			value, textTruncated := graphOverviewBoundScopeText(row.Domain, &remainingTextRunes)
			item["value"] = value
			truncated = truncated || textTruncated
		case row.Net != "":
			value, textTruncated := graphOverviewBoundScopeText(row.Net, &remainingTextRunes)
			item["value"] = value
			truncated = truncated || textTruncated
		case row.Value != "":
			value, textTruncated := graphOverviewBoundScopeText(row.Value, &remainingTextRunes)
			item["value"] = value
			truncated = truncated || textTruncated
		}
		if row.Reason != "" {
			reason, textTruncated := graphOverviewBoundScopeText(row.Reason, &remainingTextRunes)
			item["reason"] = reason
			truncated = truncated || textTruncated
		}
		if row.CompanyID != nil {
			item["company_id"] = *row.CompanyID
			if row.CompanyName != "" {
				companyName, textTruncated := graphOverviewBoundScopeText(row.CompanyName, &remainingTextRunes)
				item["company_name"] = companyName
				truncated = truncated || textTruncated
			}
			if t.cs != nil {
				companyID := *row.CompanyID
				if _, cached := expandedCompanyIDs[companyID]; !cached {
					if len(expandedCompanyIDs) >= graphOverviewCompanyExpandLimit {
						item["company_scope_truncated"] = true
						truncated = true
					} else {
						expandedCompanyIDs[companyID] = struct{}{}
						rules, err := t.cs.GetScope(companyID)
						if err == nil {
							companyScopeCache[companyID] = rules
						} else {
							companyScopeCache[companyID] = nil
						}
					}
				}
				if rules, loaded := companyScopeCache[companyID]; loaded {
					ruleCount := len(rules)
					ruleTruncated := ruleCount > graphOverviewCompanyRulesLimit
					if ruleTruncated {
						rules = rules[:graphOverviewCompanyRulesLimit]
					}
					companyScope := make([]map[string]any, 0, len(rules))
					keywords := make([]string, 0)
					for _, rule := range rules {
						if remainingTextRunes <= 0 {
							ruleTruncated = true
							break
						}
						value, textTruncated := graphOverviewBoundScopeText(
							graphOverviewCompanyRuleValue(rule),
							&remainingTextRunes,
						)
						companyScope = append(companyScope, map[string]any{
							"kind":  rule.Kind,
							"value": value,
						})
						if rule.Kind == "keyword" && value != "" {
							keywords = append(keywords, value)
						}
						if textTruncated {
							ruleTruncated = true
						}
					}
					item["company_scope"] = companyScope
					item["company_scope_count"] = ruleCount
					item["company_keywords"] = keywords
					if ruleTruncated {
						item["company_scope_truncated"] = true
						truncated = true
					}
				}
			}
		}
		out = append(out, item)
	}
	return out, total, truncated
}
'''
PATCH_NOTE = """# Eta2 changes to ARTEX 0.3.15

This source archive corresponds to the Eta2 Linux ARM64 runtime release. It is
based on upstream ARTEX 0.3.15 and remains under the upstream AGPL-3.0 license.
The embedded Web UI retains its upstream MIT license.

Eta2 changes `agent/tools.go` so `graph_overview` includes a bounded summary of
the task's existing authorized scope and the configured rules for associated
companies. It exposes at most 40 task-scope rows and 12 company rules per row,
expands at most 8 distinct companies per overview, caps each text field at 180
Unicode code points, and caps all scope text at 6,000 code points per overview.
This supplies planner context already required by
`TestGraphOverviewExpandsAssociatedCompanyScope`; it does not change the ARTEX
authorization rules or expand a task's scope.

The release workflow builds the static Web UI, runs `go test -p 1 -parallel 1
-tags embedui ./...` against a temporary PostgreSQL database, then builds the
Linux ARM64 binary. The source archive includes that build's `server/webui/dist`.
"""


def patch_source(source_root: Path) -> None:
    tools_file = source_root / "agent/tools.go"
    text = tools_file.read_text(encoding="utf-8")
    if text.count(MARKER) != 1:
        raise ValueError("ARTEX graph_overview patch marker must appear exactly once")
    if "graphOverviewTaskScope()" in text:
        raise ValueError("ARTEX graph_overview patch appears to have already been applied")
    if '\t"unicode/utf8"\n' not in text:
        if '\t"strings"\n' not in text:
            raise ValueError("ARTEX tools.go imports changed; could not add unicode/utf8")
        text = text.replace('\t"strings"\n', '\t"strings"\n\t"unicode/utf8"\n', 1)
    text = text.replace(MARKER, REPLACEMENT, 1)
    text += HELPERS
    tools_file.write_text(text, encoding="utf-8")
    notes_file = source_root / "ETA2-PATCHES.md"
    if notes_file.exists():
        raise ValueError("ARTEX Eta2 patch note already exists in the input source")
    notes_file.write_text(PATCH_NOTE, encoding="utf-8")
    print("patched=agent/tools.go")
    print("added=ETA2-PATCHES.md")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", required=True, type=Path)
    args = parser.parse_args()
    patch_source(args.source_root)


if __name__ == "__main__":
    main()
