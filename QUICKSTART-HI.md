# Hermes Personal की शुरुआत करें

[Android के लिए APK](https://github.com/akborana3/hermes-bridge/releases/latest/download/Hermes-Bridge.apk) · [रिलीज़ और चेकसम](https://github.com/akborana3/hermes-bridge/releases/latest) · [English guide](docs/guide.md)

## पहला काम बिना API key के

1. Android 8 या उसके बाद के फ़ोन पर **Hermes-Bridge.apk** इंस्टॉल करें। अगर Personal पहले से है, तो **Update** चुनें। अपना पुराना ऐप या उसका डेटा न हटाएँ।
2. होम स्क्रीन पर **Direct** रहने दें। नीचे `battery kitni hai` लिखकर भेजें। इसके लिए इंटरनेट, माइक या Accessibility की ज़रूरत नहीं है।
3. बोलने के लिए बीच की जेली दबाएँ। खींचकर छोड़ने पर वह उछलेगी। नीचे रंग चुनें और ऊपर चाँद दबाकर डार्क थीम आज़माएँ।

<p align="center">
  <a href="docs/screenshots/berry.jpg"><img src="docs/screenshots/berry.jpg" width="38%" alt="बेरी थीम में होम स्क्रीन और चैट का बटन"></a>
  <a href="docs/screenshots/grape.jpg"><img src="docs/screenshots/grape.jpg" width="38%" alt="डार्क मोड में ग्रेप थीम और आवाज़ से काम शुरू करने का बटन"></a>
</p>

## अपना मॉडल जोड़ें

**Settings → Assistant → Direct → Add provider** खोलें। अपना provider चुनें या **Custom** दबाएँ। HTTPS का base URL डालें और API key अलग फ़ील्ड में भरें। **Save → Choose model** से मॉडल चुनें या उसका पूरा ID लिखें।

सिर्फ़ बातचीत के लिए **⋮ → Studio → Chat only** चालू करें। फ़ोन पर काम करवाने के लिए इसे बंद रखें और ऐसा मॉडल चुनें जो tools चला सके। फ़ोटो या एक से छह पन्नों वाली PDF समझने के लिए vision वाला मॉडल चुनें।

## फ़ोन को कौन सी अनुमति दें

दूसरे ऐप में स्क्रीन पढ़ने, बटन दबाने या लिखने से पहले **Studio → App access → Only selected apps** चालू करके ऐप चुनें। फिर **Settings → Phone → Accessibility** में जाकर अनुमति दें। यह सुविधा निजी बातचीत भी पढ़ सकती है। जब ज़रूरत न हो, इसे Android की सेटिंग में बंद कर दें।

| आप लिखें | क्या होगा |
| --- | --- |
| `aaj ka schedule` | Calendar की अनुमति मिलने पर अगले 24 घंटे के कार्यक्रम दिखेंगे। |
| `Maps Jaipur station` | मैप्स ऐप में जगह खोजी जाएगी। |
| `Telegram Team: Hello` | Team नाम की चैट में ड्राफ़्ट तैयार होगा। जाँचकर आप खुद Send दबाएँ। |
| `WhatsApp Aman: Hello` | नाम, नंबर और मैसेज जाँचें। सही संपर्क और ज़रूरी अनुमतियाँ मिलने पर मंज़ूरी के बाद Hermes Send दबा सकता है। |
| `Call Aman` | फ़ोन की अनुमति हो तो कॉल का अनुरोध जाएगा। वरना डायलर में आप कॉल कर सकते हैं। |
| `terminal uptime` | फ़ोन कितनी देर से चल रहा है, यह दिखेगा। बाक़ी कमांड **Phone → Local terminal** में हैं। |

Telegram में अपना असली चैट नाम लिखें। `Open Telegram, search Team group and write "hello there"` में दोनों शब्द लिखे जाएँगे। मिलता-जुलता नाम हो तो सही चैट खुद चुनें। अलग ड्राफ़्ट पहले से हो तो Hermes रुक जाएगा।

## काम रोकें या फिर शुरू करें

- दूसरी ऐप में रहते हुए मंज़ूरी देने के लिए **Settings → Phone → Enable approval pop-ups** चुनें। नाम और मैसेज जाँचकर **Allow** या **Deny** दबाएँ।
- **Approve all** के बाद उसी Direct चैट में 15 मिनट तक कुछ कॉल और मैसेज बिना दोबारा पूछे जा सकते हैं। इसे तुरंत बंद करने के लिए **End now** दबाएँ। स्क्रीनशॉट, फ़ाइल में बदलाव, भुगतान वाले AI कॉल और निजी जानकारी के लिए अलग जाँच रहती है।
- काम रोकने के लिए चैट में **⋮ → Stop** दबाएँ। पहले से भेजे गए अनुरोध का असर उस ऐप में जाँचें।
- 429 या 503 आने पर उसी चैट में `retry` या `complete my last task` लिखें। बाकी अधूरे काम **Live & tasks → Tasks** में मिलेंगे। अगर कोई संदेश भेजा जा चुका है या नहीं, यह साफ़ न हो तो पहले उस चैट में जाँचें।

## आवाज़ और Live

**Direct → Live & tasks → Live** में **Start live session** दबाएँ। फिर जिस ऐप में काम करना है उसे खोलें। तैरते बटन को दबाकर लिखें, दबाए रखकर बोलें, दाएँ या बाएँ खिसकाकर कामों की सूची खोलें। दो बार दबाने से काम और Live दोनों रुकते हैं।

- `Guide Search` बटन दिखाता है। `Tap Search` उसे दबाता है। `Type hello` चुने हुए फ़ील्ड का मौजूदा टेक्स्ट बदलता है।
- **Start hands-free** से दो मिनट तक छोटे आदेश दे सकते हैं। आसपास के लोग भी आदेश दे सकते हैं। किसी निजी जगह पर “Hermes scroll down” या “Hermes pause” बोलकर देखें। “Stop” से रोकें।
- **Teach one tap** एक बार में एक बटन सीखता है। **Teach** में हर स्टेप जाँचकर सेव करें। **Setup** में रोज़ की रिपोर्ट, ऐप की पसंद और उपलब्ध होने पर **On-device speech only** चुनें।
- **Settings → Assistant → Voice & appearance** में **Speak replies aloud** चालू करें। सामान्य तौर पर Android की आवाज़ इस्तेमाल होती है। **Online voice** चुनने पर पढ़ा जाने वाला टेक्स्ट Monica.im तक जा सकता है।

## कॉल और रोज़ के सुझाव

**Calls → This phone** में SIM, WhatsApp या Telegram चुनें। ऐप कॉल के लिए Accessibility और चैट का सही नाम चाहिए। आने वाली WhatsApp या Telegram कॉल उठाने के लिए Notification access और Studio में उस ऐप का चयन ज़रूरी है। **Answer once** अगले 60 सेकंड में उसी चैनल की किसी भी कॉल को उठा सकता है। फ़ोन अनलॉक और यह स्क्रीन खुली रखें।

दूसरे Android से बातचीत में मदद के लिए पहले फ़ोन पर स्पीकर चालू करें। दूसरे पर **Calls → Second phone** खोलकर भाषा और मक़सद चुनें। पहले परिचय सुनाएँ और सामने वाले की सहमति मिलने पर ही सुनना शुरू करें। अंत में **Stop assistant** दबाएँ। [कॉल की सीमाएँ देखें](docs/guide.md#voice-and-calls)।

**Settings → Inbox → Proactive suggestions** से आने वाले कार्यक्रम, छूटी हुई कॉल और कम स्टोरेज की सूचना मिल सकती है। Android बैकग्राउंड में जाँच करने में देर कर सकता है।

## कंप्यूटर पर Hermes Agent से जोड़ें

1. **Settings → Relay → Relay setup guide → Copy prompt** से निर्देश अपने कंप्यूटर के Hermes Agent को दें। [मैनुअल सेटअप](docs/relay.md) भी उपलब्ध है।
2. Device token सिर्फ़ अपने कंप्यूटर के निजी इनपुट में डालें। इसे URL, चैट या GitHub issue में न लिखें।
3. फ़ोन पर `wss://your-host/phone` में अपना असली होस्ट डालकर **Save & connect** दबाएँ। होस्ट पर **status**, फिर **ping**, फिर **listen** चलाएँ। Relay चैट में `/phone help` से जाँचें। फ़ोन रीस्टार्ट होने पर दोबारा कनेक्ट करें।

## डेटा और अपडेट

- AI मॉडल के पास हाल के मैसेज, नोट्स, अटैचमेंट और स्क्रीन का टेक्स्ट जा सकता है। **Backup provider** चालू होने पर दूसरे provider के पास भी यही डेटा जा सकता है। दोनों का खर्च लग सकता है।
- ऐप की चैट फ़ोन पर रहती है। Android बैकअप से उसे वापस पाने की उम्मीद न रखें। पुराने 7.x preview को उसकी चैट के लिए रहने दें। नए Personal में provider दोबारा जोड़ना होगा।
- अगली बार **Settings → Assistant → App updates → Check update → Download update → Install update** दबाएँ। Android अनुमति माँगे तो वापस आकर **Install update** फिर दबाएँ। पुराने updater के लिए GitHub का टैग अभी भी `v8.0.` से शुरू होता है। [APK की जाँच करें](docs/release.md#check-a-download)।
