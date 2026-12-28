# Raw captures dataset

The raw accessibility captures for this study live in a private Hugging Face dataset.
Dataset: `barryallen16/maya-whatsapp-a11y-captures`.
URL: https://huggingface.co/datasets/barryallen16/maya-whatsapp-a11y-captures
Snapshot uploaded 2026-12-28 contains 366 files at the dataset root.
Files are the `.xml`, `.txt`, and `.png` captures taken during the study.
The layout matches the local `captures/` folder file for file.

These files contain real contact names, phone numbers, and message text.
Never commit them to git.
Never make the dataset public without understanding that public datasets are mirrored and scraped quickly.
Changing visibility back to private afterwards does not retract copies already downloaded.

## Downloading, for Vikram

You need a Hugging Face account that the dataset owner has granted access to.
The owner grants access from the dataset Settings page under Collaborators.
Then log in once and download everything into place:

```bash
hf auth login
hf download barryallen16/maya-whatsapp-a11y-captures --type dataset --local-dir a11y-study/whatsapp/captures
```

Run this from the repo root on branch `vikram-work`.
The download recreates `a11y-study/whatsapp/captures/` with the same file names the study notes reference.
A git clone of the dataset repo also works for anyone with access and a git credential helper configured for Hugging Face.

## Updating the dataset, for the owner

Run the upload from the repo root after capturing new files:

```bash
hf upload barryallen16/maya-whatsapp-a11y-captures a11y-study/whatsapp/captures --type dataset --commit-message "add whatsapp a11y study captures"
```

The `--private` flag only applies when the repo is first created.
This repo was created private on 2026-12-28 and verified private after upload.
