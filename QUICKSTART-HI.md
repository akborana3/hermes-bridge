# Hermes Personal शुरू करें

## Hermes 9.2 की Jelly होम स्क्रीन

बोलने के लिए बीच की जेली पर टैप करें। उसे खींचकर छोड़ने से वह उछलेगी। चारों तरफ़ Chats, Calls, Live & tasks और Studio के बटन हैं। अपनी आख़िरी बातचीत खोलने के लिए नीचे चैट दबाएँ।

पाँच रंगों में से एक चुनें। ऊपर चाँद दबाने से डार्क थीम चालू होगी। रंगों के पास वाला बटन जेली की हरकत रोकता है। ये सेटिंग अगली बार भी रहती हैं। शुरुआत में लोडिंग बार एक बार दिखता है।

## Relay और Direct

दोनों में **Open Telegram**, **Battery** और **Open Telegram, search testing userbot group and write hello there** जैसे आदेश फ़ोन पर ही चलते हैं। Accessibility चालू और Studio में Chat only बंद रखें। उदाहरण में सिर्फ़ **hello** लिखा जाएगा। दोनों शब्द चाहिए तो **write "hello there"** लिखें। मिलता-जुलता नाम हो तो Telegram में सही चैट चुनें। Draft अपने आप भेजा नहीं जाएगा।

चैट के ऊपर नाम दबाकर **Assistant** और **Appearance** खोलें। पुराने Relay पर इंतज़ार का समय दिखेगा। असली Thinking और Working events के लिए अपने कंप्यूटर पर relay और listener दोनों अपडेट करके फिर चलाएँ।

## Hermes का Live मोड

1. पुराने Personal APK के ऊपर Update करें। पुराने updater के लिए GitHub tag अभी भी v8.0 से शुरू होता है।
2. **Direct → Live & tasks → Start live session** में Accessibility चालू करें। फिर Telegram जैसे app में जाएँ। Live पर tap से लिखें, hold से बोलें, बाएँ या दाएँ swipe से Tasks खोलें। दो tap से तुरंत रोकें।
3. **Start hands-free** से दो मिनट तक छोटे voice commands दे सकते हैं। शांत और निजी जगह में इस्तेमाल करें। पास के लोग भी command दे सकते हैं। “Hermes scroll down” या “Hermes pause” बोलें। “Stop” से रोकें।
4. **Guide Search** बटन दिखाता है। **Tap Search** उसे दबाता है। **Type hello** पहले से चुने हुए field का text बदलता है। इन commands के लिए मॉडल नहीं चाहिए।
5. चलते काम को बदलने के लिए Live दबाएँ। **Tasks** में अधूरे और नए काम अलग रहते हैं। अगला काम चुनकर चलाएँ। **Teach one tap** सिर्फ़ अगला navigation button सीखता है। हर step के लिए इसे फिर से दबाएँ और **Teach** में जाँचकर save करें।
6. **Setup** में offline speech, app की preferences, fast model और रोज़ का local summary चुनें। हर model test एक API request भेजता है और खर्च हो सकता है। हमेशा mic या screen video चालू नहीं रहता।


[नया APK](https://github.com/akborana3/hermes-bridge/releases/latest) · [Relay का setup prompt](README.md#prompt-to-activate-your-own-hermes-relay)

## पहली बार

अगर फ़ोन पर Hermes 7.1 है तो उसे रहने दें। उसमें पुरानी chats और provider settings हैं। Personal का अपना अलग storage है। पहली बार provider फिर से जोड़ना होगा।

1. **Settings → Assistant → Direct** खोलें। **Add provider** से provider चुनें। अपने server के लिए **Custom** चुनें और HTTPS base URL, API key और model ID भरें।
2. **Choose model** में ऐसा model चुनें जो tool calling समझता हो। सिर्फ़ बातचीत करनी हो तो **Studio → Chat only** चालू करें।
3. **Settings → Phone** में Accessibility चालू करें। अब हर app का package नाम डालना ज़रूरी नहीं है। अगर आप सिर्फ़ चुने हुए apps में काम कराना चाहते हैं, तो **Open Studio → App access → Only selected apps** चालू करें। Notifications के लिए apps अलग से चुनें।
4. Home पर चेहरा दबाकर बोलें या नीचे लिखें। पहले `battery` लिखकर जाँचें। Direct में यह command बिना model के भी चलती है।

## किस काम के लिए क्या चाहिए

| बोलें या लिखें | क्या करना होगा |
| --- | --- |
| `Call Aman` | Contacts और Outgoing calls दें। नंबर जाँचकर मंज़ूरी दें। फ़ोन की अनुमति नहीं दी तो dialer में खुद Call दबाएँ। |
| `WhatsApp Aman: hello` | Contacts और Accessibility दें। अगर Only selected apps चालू है, तो WhatsApp भी चुनें। नाम, नंबर और message एक बार जाँचें। अगर दो नंबर मिलें या chat का नाम अलग दिखे, तो खुद सही व्यक्ति चुनें। |
| `Maps Jaipur station` | जगह की जाँच करके Maps खोलने की मंज़ूरी दें। |
| `aaj ka schedule` | Calendar दें। यह अगले 24 घंटे के events देखता है। |
| `terminal uptime` | यह read-only command सीधे चलती है। बाकी उपलब्ध commands **Phone → Local terminal** में हैं। |

Chat के ऊपर फ़ोन का निशान आपको voice home पर लाता है। लगातार बोलकर बात करने के लिए Direct chat के मेनू में **Talk in chat** चुनें। काम रोकने के लिए उसी मेनू के task controls खोलें।

## दूसरे app से बाहर आए बिना मंज़ूरी दें

**Settings → Phone → Enable approval pop-ups** पर जाएँ और Android में दूसरे apps के ऊपर दिखाने की अनुमति दें। साधारण navigation, search और message draft के लिए हर बार मंज़ूरी नहीं माँगी जाती। भेजने या कॉल करने से पहले सामान्य तौर पर पूछेगा। अगर Android pop-up रोकता है तो **Show alerts** चालू रखें। Notification दबाकर उसी chat में जा सकते हैं।

**Direct chat → ⋮ → Approve all** चालू करने पर उसी chat के अगले कामों में message भेजना और call करना भी बिना दोबारा पूछे हो सकता है। दूसरी app पर जाने से session जारी रहता है। **End now** से तुरंत बंद करें। 15 मिनट बाद, स्क्रीन बंद होने पर या chat बंद करने, Pause या Stop दबाने पर यह बंद हो जाता है।

Paid AI calls, screenshot, निजी जानकारी पढ़ने, files बदलने और भुगतान या सुरक्षा से जुड़े पहचाने गए controls के लिए अलग जाँच बनी रहती है। Relay को इस session की मंज़ूरी नहीं मिलती। App के button का नाम देखकर जोखिम का अंदाज़ा लगाया जाता है, इसलिए अनजान app में अपने फ़ोन पर नज़र रखें।

## बिना पूछे सुझाव

**Settings → Inbox → Proactive suggestions** चालू करें। Calendar से अगले दो घंटे का event और Call history से पिछले 24 घंटे की अनदेखी missed calls मिलती हैं। फ़ोन में 1 GB से कम जगह बची तो storage का सुझाव दिखता है। **Show alerts** की अनुमति देने पर notification भी मिलती है। Android background checks को देर से चला सकता है।

## Relay और incoming requests

- अपने कंप्यूटर के Hermes Agent को [setup prompt](README.md#prompt-to-activate-your-own-hermes-relay) दें। Device token सिर्फ़ अपने host पर private input में डालें। उसे किसी chat या GitHub issue में न लिखें।
- **Relay** में अपने server का `wss://…/phone` URL डालकर **Save & connect** दबाएँ। Agent से ping जाँच करवाएँ। Chat के जवाबों के लिए listener चलना चाहिए। Relay chat में `/phone help` से उपलब्ध shortcuts दिखते हैं।
- **Home → Phone calls → This phone** में SIM, WhatsApp या Telegram चुनें। Direct chat में `Call Aman`, `WhatsApp call Aman` या `Aman ko Telegram par call karo` लिखें। App calls के लिए Accessibility और सही chat का नाम ज़रूरी है।
- Incoming SIM call उठाने के लिए Answer calls दें। Telegram और WhatsApp के लिए Notification access दें और Studio → App access में app चुनें। Answer तभी दिखेगा जब app सही notification action दे। वरना उसी app में call उठाएँ।
- अगली एक call के लिए channel चुनकर **Answer once → Auto-answer next … call** दबाएँ। 60 सेकंड तक इसी screen पर unlocked रहें। उस app का कोई भी caller कमरे की आवाज़ सुन सकता है। Full-screen call आने पर यह रुक सकता है। SIM के लिए Android 12+, Phone state और Answer calls चाहिए।
- Android 13 पर Hermes उसी फ़ोन की call में सीधे अपनी आवाज़ नहीं भेज सकता। पहला फ़ोन speaker पर रखें। दूसरे Android पर Hermes में provider और model चुनें। **Phone calls → Second phone** खोलकर mic दें, भाषा चुनें और परिचय सुनाएँ। सामने वाले की सहमति के बाद ही listening शुरू करें। आवाज़ speech service और शब्द AI provider के पास जा सकते हैं। Call खत्म होने पर **Stop assistant** दबाएँ। Caller का काम chat में देखकर ही submit करें।
- Telegram में सिर्फ़ draft के लिए `Telegram Team: Hello` लिखें। पुराना draft अलग हो तो Hermes रुकेगा। 429 या 503 के बाद उसी chat में `retry` या `complete my last task` लिखें। अगर पहले action का नतीजा साफ़ नहीं है तो उसे जाँचकर नया निर्देश दें।

## अगली बार update

**Settings → Assistant** के नीचे **Check update → Download update → Install update** चुनें। Android की अनुमति माँगी जाए तो Hermes को install की अनुमति दें और वापस आकर **Install update** फिर से दबाएँ। पुराने Personal app पर **Update** का विकल्प आना चाहिए। अगर ऐसा न हो तो uninstall या clear data न करें। Package और signing certificate जाँचें।

सिर्फ़ repository owner को पहली बार [GitHub Actions secret](https://github.com/akborana3/hermes-bridge/settings/secrets/actions/new) बनाना है। नाम `PREVIEW_KEYSTORE_BASE64` रखें और निजी signing backup की पूरी एक लाइन उसकी value में डालें। सुरक्षित offline copy रखें। यह signing key किसी और को न दें।
