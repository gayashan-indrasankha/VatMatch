---
name: explain
description: Write or improve a learning note in docs/learn/, or quiz Gayashan on a part of VatMatch before an interview. Use when a task asks for a learning note, or when Gayashan says "explain" or "quiz me".
argument-hint: "[matching | xml | imports | approvals | evaluation | any topic]"
---

# Explaining VatMatch

Gayashan has to understand, change and defend this code in an interview, and did not type most of it. A note is good when Gayashan can close it and explain the topic on a whiteboard.

## Writing a note

`docs/learn/<topic>.md`, one to two pages:

1. **The problem**, in three sentences, with an example that a shop owner would understand.
2. **The idea**, with a small drawing or table.
3. **Walk through the code**: at most five places as `file:line`, in the order they run, each with one sentence that says why it is there.
4. **What could go wrong**: the mistake a beginner would make, and the test that catches it.
5. **What was not chosen**, and when it would be the better choice.
6. **Five questions an interviewer could ask**, with short answers. At least two start with "What if".
7. **Try it yourself**: one small change to make by hand, which test should fail, and how to undo it.

Use the real code. Check every `file:line` before you finish. Do not praise the code.

## Quizzing

Ask one question at a time and wait. Start with "tell me what this does", then "why like this", then "what if". After each answer say what was right, what was missing, and where to look. Do not give the answer before Gayashan has tried. End with the two topics to read again.
