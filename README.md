# Future Self Letter Platform

A Java Swing desktop app for writing time-locked, encrypted letters to your future self, delivered by email on a date you choose.

## About
You write a letter with rich text, photos, goals and a mood tag, then pick a delivery date and a lock date and seal it. After the lock date the letter is hidden and cannot be opened or edited until it is delivered. Once it arrives, you can read it next to a reply to your past self and mark each goal as Achieved, In progress or Dropped.

## Features
- Sign up and log in (passwords stored only as salted PBKDF2-HMAC-SHA256 hashes)
- Dashboard with Drafts, Scheduled, Sealed Vault, Delivered and Goals Tracker views
- Rich-text editor with autosave, photo attachments (up to 5 MB) and goals
- Delivery and lock dates with quick presets, including a 1-minute demo preset
- Time-lock sealing: sealed content stays hidden until delivery
- Reminder email 7 days before delivery, then the letter itself on the delivery date
- Email through SMTP over SSL, with an HTML copy of every email saved in a local outbox
- Optional backup email address
- Review page with reply and goal status, plus export to text or HTML
- All data encrypted at rest with AES-256-GCM

## Security
- Passwords are never stored, only a salted hash (PBKDF2-HMAC-SHA256, 120,000 iterations)
- A second, separate salt derives the AES-256-GCM key that encrypts all letters
- Any tampering with the stored file is detected when it is decrypted

## Requirements
- Java 8 or later

## How to run
1. Clone or download this repository.
2. Open it in Eclipse (or any Java IDE).
3. Run the `SoftwareEng` class (package `main`).


Or from a terminal, in the project folder:

```bash
javac -d out main/SoftwareEng.java
java -cp out main.SoftwareEng
```

## Quick demo
1. Create an account and log in.
2. Click **New Letter**, write something and add a goal.
3. Choose the **1m (Demo)** preset and click **Seal & Schedule**.
4. Watch the letter move to Sealed, then Delivered.
5. Open **Outbox** to see the email that was produced.

## Where data is stored
Everything is kept in `~/.futureself` on your computer, and emails are saved to `~/.futureself/outbox`. No server is involved. Delivery works only while the app is open.

## Limitations
- Desktop only (no web or mobile version)
- Letters are delivered only while the application is running
- No automatic backups and no password reset by email

## Team
- Abeer Zafar Lodhi (F25CSC016)
- Zia Sani (F25CSC029)
- Abdullah Naz (F25CSC010)

Supervisor: Muhammad Umer Mehmood
Software Engineering, Salim Habib University, Karachi
