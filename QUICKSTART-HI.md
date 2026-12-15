# Hermes Personal शुरू करें

[नया APK](https://github.com/akborana3/hermes-bridge/releases/latest) · [Relay का setup prompt](README.md#prompt-to-activate-your-own-hermes-relay)

## पहली बार

अगर फ़ोन पर Hermes 7.1 है तो उसे रहने दें। उसमें पुरानी chats और provider settings हैं। Personal का अपना अलग storage है। पहली बार provider फिर से जोड़ना होगा।

1. **Settings → Assistant → Direct** खोलें। **Add provider** से provider चुनें। अपने server के लिए **Custom** चुनें और HTTPS base URL, API key और model ID भरें।
2. **Choose model** में ऐसा model चुनें जो tool calling समझता हो। सिर्फ़ बातचीत करनी हो तो **Studio → Chat only** चालू करें।
3. **Phone → Open Studio → App access** में वही apps चुनें जिनमें काम कराना है। **Phone** टैब में ज़रूरत के हिसाब से permissions दें।
4. Home पर चेहरा दबाकर बोलें या नीचे लिखें। पहले `battery` लिखकर जाँचें। Direct में यह command बिना model के भी चलती है।

## किस काम के लिए क्या चाहिए

| बोलें या लिखें | क्या करना होगा |
| --- | --- |
| `Call Aman` | Contacts और Outgoing calls दें। नंबर जाँचकर मंज़ूरी दें। फ़ोन की अनुमति नहीं दी तो dialer में खुद Call दबाएँ। |
| `WhatsApp Aman: hello` | Contacts, WhatsApp app access और Accessibility दें। नाम, नंबर और message एक बार जाँचें। अगर दो नंबर मिलें या chat का नाम अलग दिखे, तो खुद सही व्यक्ति चुनें। |
| `Maps Jaipur station` | जगह की जाँच करके Maps खोलने की मंज़ूरी दें। |
| `aaj ka schedule` | Calendar दें। यह अगले 24 घंटे के events देखता है। |
| `terminal uptime` | स्थानीय command की मंज़ूरी दें। बाकी उपलब्ध commands **Phone → Local terminal** में हैं। |

Chat के ऊपर फ़ोन का निशान आपको voice home पर लाता है। लगातार बोलकर बात करने के लिए Direct chat के मेनू में **Talk in chat** चुनें। काम रोकने के लिए उसी मेनू के task controls खोलें।

## बिना पूछे सुझाव

**Settings → Inbox → Proactive suggestions** चालू करें। Calendar से अगले दो घंटे का event और Call history से पिछले 24 घंटे की अनदेखी missed calls मिलती हैं। फ़ोन में 1 GB से कम जगह बची तो storage का सुझाव दिखता है। **Show alerts** की अनुमति देने पर notification भी मिलती है। Android background checks को देर से चला सकता है।

## Relay और incoming requests

- अपने कंप्यूटर के Hermes Agent को [setup prompt](README.md#prompt-to-activate-your-own-hermes-relay) दें। Device token सिर्फ़ अपने host पर private input में डालें। उसे किसी chat या GitHub issue में न लिखें।
- **Relay** में अपने server का `wss://…/phone` URL डालकर **Save & connect** दबाएँ। Agent से ping जाँच करवाएँ। Chat के जवाबों के लिए listener चलना चाहिए। Relay chat में `/phone help` से उपलब्ध shortcuts दिखते हैं।
- **Inbox → Create voice link** से एक व्यक्ति को private link भेज सकते हैं। दस मिनट में वह एक request दे सकता है। बोले हुए शब्द पहले उसके browser में draft बनते हैं। AI के सवालों के लिए server पर अलग setup और caller की सहमति चाहिए।
- **Review in chat** में request पढ़ें। अनजान व्यक्ति की बात पर पैसे, PIN या OTP साझा न करें। Task तभी शुरू होगा जब आप खुद उसे submit करेंगे।
- **Answer ringing call** से सामान्य SIM call उठाने का अनुरोध जाता है। उस पर बातचीत आपको खुद करनी होगी।

## अगली बार update

Settings के नीचे **Check update → Download update → Install update** चुनें। Android की अनुमति माँगी जाए तो Hermes को install की अनुमति दें और वापस आकर **Install update** फिर से दबाएँ। पुराने Personal app पर **Update** का विकल्प आना चाहिए। अगर ऐसा न हो तो uninstall या clear data न करें। Package और signing certificate जाँचें।

सिर्फ़ repository owner को पहली बार [GitHub Actions secret](https://github.com/akborana3/hermes-bridge/settings/secrets/actions/new) बनाना है। नाम `PREVIEW_KEYSTORE_BASE64` रखें और निजी signing backup की पूरी एक लाइन उसकी value में डालें। सुरक्षित offline copy रखें। यह signing key किसी और को न दें।
