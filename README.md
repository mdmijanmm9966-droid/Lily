# Lily Boss AI — Unified Android Assistant (With Persistent Boss Memory)

এই প্রজেক্টে তিনটি প্রজেক্ট একত্রিত করা হয়েছে:
1. **Gemini Live Real-Time Voice & Phone Control** (অ্যাক্সেসিবিলিটি ট্যাপ, স্ক্রল, টাইপ, কল, হোয়াটসঅ্যাপ, ফ্ল্যাশলাইট, লোকেশন, মুড)
2. **Messenger-Style Floating Doll + Bottom (×) Drop Zone** (`LilyUnifiedCoreEngine.kt`) — AirPods/Bluetooth রাউটিং, কল আসলে অটো-পজ ও বস ভয়েস লক।
3. **Dual Lily Agents (লিলি-১ ও লিলি-২), Built-in Browser + APK Box, Contacts Vault, Voice Lab, Auto-Reply & Daily News**।
4. **Boss Memory Vault (`BossMemoryVault.kt`)** — বসের সব কথাবার্তা, ব্র্যান্ড ও দোকানের তথ্য স্থায়ীভাবে সেভ থাকে এবং প্রতিটি চ্যাট ও ভয়েস সেশনে লিলি তা মনে রাখে।

## GitHub-এ পোস্ট করে APK বিল্ড করার নিয়ম
1. এই `.zip` ফাইলটি আনজিপ করুন।
2. GitHub-এ নতুন একটি রিপোজিটরি (Private রাখুন কারণ `app/lily-release.p12` সাইনিং কী ভেতরে আছে) তৈরি করুন।
3. ফোল্ডারের ভেতরের সব ফাইল (`.github/workflows/build.yml` সহ) রিপোজিটরিতে আপলোড বা `git push` করুন:
   ```bash
   git init
   git add -A
   git commit -m "Lily Boss AI Unified v2.0 with Boss Memory"
   git branch -M main
   git remote add origin https://github.com/YOUR_USERNAME/YOUR_REPO.git
   git push -u origin main
   ```
4. GitHub-এর **Actions** ট্যাবে গিয়ে `Build Lily APK` ওয়ার্কফ্লো শেষ হলে **Artifacts** থেকে `Lily-debug-apk` ডাউনলোড করুন।

## নতুন যোগ হয়েছে (v2.3)
- **ভয়েস মেসেজ সেন্ডার:** `app/src/main/java/com/lily/assistant/voice/` (`VoiceMessageSender`, `VoiceCommandRouter`) — ভয়েস রেকর্ড, টেক্সট থেকে ভয়েস ফাইল, WhatsApp/Messenger-এ পাঠানো, AirPods/Bluetooth রাউটিং।
- **মাইক কনফ্লিক্ট ফিক্স:** `LilyMicConflictResolver.kt` — WhatsApp/Messenger ভয়েস পাঠানোর সময় লিলি মাইক ছেড়ে দেয়, ৮০০ms পর আবার চালু হয়।
- **সার্ভার বট:** `server_bot/agent.js` (Node.js)।
- বাদ দেওয়া হয়েছে: 10 Action (TenAction) সব, ডুপ্লিকেট `.java` মাইক রিজলভার ও উদাহরণ ফাইল, পুরনো prebuilt APK।
- ঠিক করা হয়েছে: ভিশন ফিচারের লাইব্রেরি (`mlkit`, `camerax`) ও পারমিশন, `AgentsActivity` manifest-এ।

## লাইসেন্স চালু করতে
`LicenseActivity.kt` `app/src/main/kotlin/com/lily/assistant/` এ রাখুন, তারপর `sh enable_license.sh`।

## নতুন ডিজাইন (v2.4 — LiliDesign)
- নিচে বটম নেভিগেশন: **🏠 হোম | 🤖 এজেন্ট | 👁 ভিশন | ⚙ সেটিংস** (Chat, Memory, Tools হোম পেজ থেকে খোলে)।
- একই ব্যাকগ্রাউন্ড ছবি সব পেজে, শুধু রঙের টিন্ট বদলায়: হোম = আসল (হালকা ডার্ক), এজেন্ট = বেগুনি, ভিশন = নীল, সেটিংস = সবুজ। ছবি `centerCrop`, জুম/বিকৃতি নেই।
- নতুন `VisionScreen.kt`: ক্যামেরা, স্ক্রিন, গ্যালারি, OCR — আসল Vision ম্যানেজারের সাথে যুক্ত।
- ডিজাইনের XML/Fragment ডেমো নেওয়া হয়নি; একই লুক Compose-এ আসল স্ক্রিনগুলোর উপরেই বসানো হয়েছে।

## কম্পাইল এরর ফিক্স (আগের বিল্ডে ফেইল করা জায়গা)
- `LilyEngine.kt`: `memCtx` স্কোপের বাইরে ছিল — ওপরে আনা হয়েছে।
- `AllScreens.kt`: ডুপ্লিকেট `val context` বাদ।
- `build.gradle`: `kotlinx-coroutines-play-services` যোগ (ML Kit `.await()` এর জন্য)।

## v2.5 — এয়ারপড ও ভয়েস মেসেজ ফিক্স
- **এয়ারপড/ব্লুটুথ রাউটিং:** `AudioIO.kt` এখন ব্লুটুথ হেডসেট (SCO/BLE) খুঁজে সাউন্ড ও মাইক সেখানে পাঠায়। হেডসেট পরে কানেক্ট/ডিসকানেক্ট হলেও অটো বদলায়। পুরনো ফোনে (Android 11-) SCO ফলব্যাক আছে। হেডসেট না থাকলে স্পিকার।
- **মাইক ছাড়া:** WhatsApp / Messenger / Telegram / Viber / Instagram সামনে এলে লিলি ঘুমিয়ে মাইক ছেড়ে দেয়, বেরোলে ০.৮ সেকেন্ড পর আবার জাগে (`MicYield.kt`, Accessibility দরকার)। বন্ধ করতে Prefs `mic_yield` = `0`।
- **ভয়েস মেসেজ টুল:** লিলিকে বললে `send_voice_message` টুল চলে — কথা ভয়েস ক্লিপ হয়ে WhatsApp/Messenger-এ খোলে (`VoiceMessageTool.kt`)।
