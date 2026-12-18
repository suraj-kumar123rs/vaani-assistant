# Vaani (वाणी)

A voice assistant for elders in the family. Tap the mic, speak in Hindi, and Vaani does the work on the phone and tells you when it is done.

Developer: **Suraj Kumar** · surajkumar805122@gmail.com

## What works now (Step 1 + 2)

- Home-screen widget (small round mic). One tap opens Vaani and starts listening.
- The conversation keeps going after a task: Vaani says the result, asks "और कुछ करना है, या मैं जाऊँ?" and keeps listening for about 3 minutes after the last thing you said (20 seconds if you say nothing at all). Then it stops by itself, so there is no always-on service and no battery drain.
- While active it shows a notification and a small floating mic (tap it to stop), and it keeps listening even when WhatsApp or YouTube is in front.
- Hindi speech to text -> Gemini -> Hindi voice reply.
- Always asks "haan?" before a call or WhatsApp message.
- Call a contact, open a WhatsApp chat with the message already typed, play on YouTube, search on Spotify, open any app, set an alarm.
- Speaks the result ("हो गया...") or tells the user which button to press when a step needs their finger.
- Settings: assistant name (Vaani / Jarvis / Suraj / Laxmi / Mitra / Sakhi / custom), male or female style, voice, speed, nicknames.
- About screen with developer name and email.

Not yet: WhatsApp auto-send / video calls and reading what is on another app's screen, such as a gold rate (both need AccessibilityService, Step 3), reading incoming messages, emergency button, wake word.

## Build the APK (no Android Studio needed)

1. Create a GitHub repo and push this folder.
2. Open the **Actions** tab -> *Build Vaani APK* -> it runs by itself (or press *Run workflow*).
3. When it finishes, download the artifact **Vaani-debug-apk**, unzip, install `app-debug.apk` on the phone.

Local build: `./gradlew assembleDebug` (JDK 17 + Android SDK).

## First-time setup on each phone

1. Open Vaani. It opens Settings by itself the first time.
2. Paste a free **Gemini API key** from https://aistudio.google.com/apikey and press **Save**.
   If the default model name stops working, change it in Settings (the page https://ai.google.dev/gemini-api/docs/models lists current names). **Gemini connection test** checks it.
3. Press **Permissions do** and allow Microphone, Contacts, Phone and Notifications. Then press **Overlay permission do** and allow "Display over other apps" (needed for the floating mic and for opening the next app while another app is in front).
4. Pick name, voice and speed. **Awaaz badlo** cycles through the phone's Hindi voices and speaks a sample. If none are found: phone Settings -> Text-to-speech -> Google -> install Hindi.
5. Put family nicknames in the box, one per line, e.g. `बेटा = Rahul Kumar`.
6. Add the **Vaani** widget to the home screen (long-press home -> Widgets).

Settings are hidden from elders: **long-press the "Vaani" title** on the main screen.

## Notes

- Only contact *names* (never numbers) are sent to Gemini, so it can pick the right person. Numbers stay on the phone.
- The Gemini and YouTube keys are stored on the phone only (not in the APK).
- Speech recognition uses Google's online recogniser, so the phone needs internet.
- Pressing the green **Send** button in WhatsApp is still done by the user in this version.

## v1.2 — Accessibility (Step 3)

Settings me "Accessibility chalu karo" dabaiye aur Vaani ko ON kijiye. Android 13+ par pehle
App info > upar teen bindu > "Allow restricted settings" dabana padega.

Isse Vaani:
- WhatsApp message ka Send button khud dabata hai
- WhatsApp voice / video call lagata hai (haan bolne ke baad)
- Dusre app ki screen ka text padhkar jawab deta hai (jaise gold rate)

Safety: screen sirf tab padhi jaati hai jab aap kehte hain. Bank / UPI / wallet apps band hain.
WhatsApp ke button labels version ke hisaab se badal sakte hain; na mile to Vaani aapko batayegi kya dabana hai.

Developer: Suraj Kumar · surajkumar805122@gmail.com
