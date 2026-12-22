---
name: frontend-design
description: >-
  Distinctive production UI for BugFlow. Use when redesigning login, marketing
  surfaces, or avoiding generic AI aesthetics. Prefer subject-matter visuals.
---

# Frontend Design (BugFlow)

Inspired by Anthropic frontend-design + vue-login split-pro.

## Login direction (current)

- Aesthetic: industrial ops / closed-loop tooling (not pastel SaaS, not purple glow)
- Layout: split-pro — left product narrative (~55%), right auth card (~45%)
- Brand first: BugFlow name is hero on the left; form is secondary
- Atmosphere: primary-tinted glows + subtle grid, theme via `--bf-primary`
- Motion: staggered rise for pipeline chips; soft glow drift
- Content must be real product copy (禅道 → 任务 → AI 修复 → 复核), no filler

## Do

- Keep Element Plus form controls
- Follow `theme.ts` CSS variables
- Mobile: stack story above form

## Don't

- Generic left-dark / right-white empty split
- Purple gradients, Inter-only look, emoji decoration
- Fake metrics or themed button copy ("Authenticate Session")