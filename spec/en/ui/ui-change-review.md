English · [简体中文](../../zh/ui/ui-change-review.md)

# UI change review

Audience: agents and developers changing Compose UI.

This document owns the UI change draft and approval workflow linked from `AGENTS.md`. Apply the [Gimi visual language](visual-language.md) when preparing drafts. The workflow applies to UI changes; editing these specifications alone does not require a draft.

## Workflow

- Small, localized adjustments (spacing, alignment, theme colors, moving an existing button, or matching an already-approved pattern) may be implemented directly. No separate design draft, image-delivery question, or design approval is required. If scope or intended appearance is unclear, the agent may ask the developer whether to proceed directly; that consultation is optional, not an approval gate. Existing preview maintenance and proportional verification still apply.
- For any other UI change, prepare an isolated design draft before implementation. Default to a self-contained lightweight HTML prototype under the ignored `temp/` directory: model the mobile viewport frame, component hierarchy, light and dark themes, and switchable interaction states so it can be opened and reviewed directly in a browser. An isolated `@Preview @Composable` draft is acceptable when explicitly preferred or when the change is best reviewed in Compose. The repository does not provide a dedicated prototype skill; do not depend on one.
- At the start of a task that needs a draft, ask whether the user wants rendered design images for remote review, unless a preference for that task is already known. Wait for the answer before choosing the image-delivery branch; draft preparation may continue meanwhile.
- If images are requested, render the actual draft (browser capture of the HTML prototype or a Compose preview capture), inspect the captures, and provide viewable images in the conversation before asking for design approval. Include light/dark themes and the relevant changed states; keep image artifacts under `temp/`. Source files, file links, and compilation success do not satisfy image delivery. If rendering is unavailable, explain the specific blocker and agree on an alternative with the user.
- If images are declined, skip rendering and delivery and present the draft (for example, the HTML prototype file link) with a concise description. Declining images does not waive design approval unless the user explicitly says so.
- For changes requiring a draft, present it for review. Implementation may start only after the user explicitly confirms the design, unless the user explicitly waives this step.
- Keep the draft isolated from production wiring: no ViewModel/repository changes yet. Once approved, implement the validated design in real Compose screens, wire up state, delete throwaway HTML/draft files and prototype-only dependencies under `temp/`, and maintain production `@Preview` fixtures.

## Interaction continuity and motion

- Translate feedback about feel into an observable interaction problem before choosing an animation: examine input response, state transitions, layout changes, and component lifetime. Choose timing and motion for the context; longer durations alone do not establish smoothness.
- Preserve the control's information and accessibility contract while changing its motion. Visual feedback, gesture position, and committed business state may need separate representations; choose synchronization and settling behavior according to the interaction rather than assuming they must update identically.
- Keep transitions coherent across affected content, geometry, and lifecycle. Where an exit transition is intended, keep the outgoing content available until it completes. Define how repeated input, interruption, cancellation, and external state updates are handled for the relevant interaction.
- Prefer changes within the owning component or feature. Generalize a shared interface only for a current reuse need, and check caller compatibility and framework API constraints before exposing new types.

## Completion and verification

After approval, retain production `@Preview` fixtures for relevant visual and conditional states using fixture data and light/dark themes. Remove only the isolated draft and dependencies used solely by that draft. Follow the proportional compilation and manual device verification rules in [Testing and verification](../testing/testing.md); this workflow does not add automated UI interaction, layout, or screenshot tests.

Before reporting completion, identify the applicable branch (small adjustment or design draft), any image preference and explicit design approval/waiver, the previews maintained, and the verification actually performed. An image-delivery preference, approval, or waiver already supplied for the task remains valid; do not ask again.

Match evidence to the claim: previews establish static states, builds establish compilation, and deployment establishes delivery. Assess motion and interaction through actual use or a recording of the affected paths before reporting their visual quality as verified. Choose representative paths and interruption cases for the change; state any unverified behavior explicitly.
