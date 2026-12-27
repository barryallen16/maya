export const PAYMENT_REFUSAL = "Sorry, payment Maya pannaadhu.";
export const DEFAULT_CLARIFY_LEFT = 2;
export const DEMO_CONTACTS = ["Amma", "Appa", "Priya", "Arjun"];

export const PACKAGES = {
  SWIGGY: "in.swiggy.android",
  ZOMATO: "com.application.zomato",
  BLINKIT: "com.grofers.customerapp",
  UBER: "com.ubercab",
  SPOTIFY: "com.spotify.music",
  YOUTUBE: "com.google.android.youtube",
  YOUTUBE_MORPHE: "app.morphe.android.youtube",
  YOUTUBE_MUSIC: "com.google.android.apps.youtube.music",
  NETFLIX: "com.netflix.mediaclient",
  INSTAGRAM: "com.instagram.android",
  TELEGRAM: "org.telegram.messenger",
  GMAIL: "com.google.android.gm",
  MAPS: "com.google.android.apps.maps",
  PLAY_STORE: "com.android.vending",
  CHROME: "com.android.chrome",
  GOOGLE_APP: "com.google.android.googlequicksearchbox",
  WHATSAPP: "com.whatsapp",
  DIALER: "tel",
  SMS: "sms",
};

const APP_ALIASES = [
  { names: ["youtube music", "yt music"], pkg: PACKAGES.YOUTUBE_MUSIC, label: "YouTube Music" },
  { names: ["youtube", "yt"], pkg: PACKAGES.YOUTUBE, label: "YouTube" },
  { names: ["spotify"], pkg: PACKAGES.SPOTIFY, label: "Spotify" },
  { names: ["swiggy"], pkg: PACKAGES.SWIGGY, label: "Swiggy" },
  { names: ["zomato"], pkg: PACKAGES.ZOMATO, label: "Zomato" },
  { names: ["blinkit"], pkg: PACKAGES.BLINKIT, label: "Blinkit" },
  { names: ["netflix"], pkg: PACKAGES.NETFLIX, label: "Netflix" },
  { names: ["google maps", "maps"], pkg: PACKAGES.MAPS, label: "Google Maps" },
  { names: ["play store"], pkg: PACKAGES.PLAY_STORE, label: "Play Store" },
  { names: ["chrome"], pkg: PACKAGES.CHROME, label: "Chrome" },
  { names: ["google"], pkg: PACKAGES.GOOGLE_APP, label: "Google" },
  { names: ["uber"], pkg: PACKAGES.UBER, label: "Uber" },
];

const SEARCH_APPS = new Set([
  PACKAGES.SWIGGY,
  PACKAGES.ZOMATO,
  PACKAGES.BLINKIT,
  PACKAGES.UBER,
  PACKAGES.SPOTIFY,
  PACKAGES.YOUTUBE,
  PACKAGES.YOUTUBE_MORPHE,
  PACKAGES.YOUTUBE_MUSIC,
  PACKAGES.NETFLIX,
  PACKAGES.MAPS,
  PACKAGES.PLAY_STORE,
  PACKAGES.CHROME,
  PACKAGES.GOOGLE_APP,
]);

const ENTITY_APPS = new Set([
  PACKAGES.UBER,
  PACKAGES.YOUTUBE,
  PACKAGES.YOUTUBE_MORPHE,
  PACKAGES.INSTAGRAM,
  PACKAGES.TELEGRAM,
  PACKAGES.GMAIL,
  PACKAGES.MAPS,
  PACKAGES.PLAY_STORE,
  PACKAGES.DIALER,
  PACKAGES.SMS,
]);

const BLOCK_QUICK_REGEX = /\b(cancel|delete|remove|stop|snooze|dismiss|change|edit|move|turn off|off|message|msg|text|whatsapp|tell|ask|search|play|watch|video|youtube|read|reply|and|then|connect|turn|toggle|enable|disable|tap|scroll|type)\b/i;
const DURATION_PART_REGEX = /(\d+(?:\.\d+)?)(?:-|\s*)(h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)\b/gi;
const ALARM_REGEX = /^(?:set|put|add|make|create|wake me up with)?\s*(?:an?|me an?)?\s*alarm\s+(?:for|at)\s+(\d{1,2})(?:[:. ](\d{2}))?\s*(am|pm)?$|^alarm\s+(\d{1,2})(?:[:. ](\d{2}))?\s*(am|pm)?$/i;
const WAKE_AT_REGEX = /^wake me(?: up)?\s+at\s+(\d{1,2})(?:[:. ](\d{2}))?\s*(am|pm)?$()()()/i;
const RELATIVE_ALARM_REGEX = /^(?:(?:set|put|add|make|create)\s+)?(?:an?\s+|me\s+an?\s+)?alarm\s+(?:in|after|for)\s+(.+)$|^wake me(?: up)?\s+(?:in|after)\s+(.+)$/i;
const TIME_QUESTION = /^(?:(?:what(?:'s| is) the |what )?time(?: is it| now| please| enna| ennachu| evlo| aachu| kya (?:hai|hua))?|(?:can you )?(?:tell me |say )(?:the )?(?:time|current time)(?: now)?|(?:the )?current time|(?:ippo |ipo |ippa )?(?:mani|time) (?:enna|evlo|ennachu|aachu|enna aachu)|(?:ippo |ipo )?enna (?:time|mani)(?: aachu)?|kya time hai|time kya hai|kitne baje(?: hai| hain)?)$/;
const DATE_QUESTION = /^(?:what(?:'s| is) (?:the |today's )?(?:date|day)(?: today)?|what(?:'s| is) today(?:'s date)?|today'?s date|what day is (?:it|today)|(?:can you )?tell me (?:the |today's )?date|(?:today |innaikku |inniki |inaiku |indha )?(?:date|thethi|kizhamai) (?:enna|ennachu)|(?:innaikku|inniki|inaiku) enna (?:date|kizhamai|naal|thethi)|aaj (?:kya date hai|kaunsa din hai|kya din hai))$/;
const MEDIA_PATTERNS = [
  ["next", /^(?:play )?(?:the )?(?:next|adutha|aduththa)(?: song| track| paatu| video)?(?: podu| play pannu| pannu| please)?$|^skip(?: this)?(?: song| track)?$/],
  ["previous", /^(?:play )?(?:the )?(?:previous|prev|munthaiya|mundhina|pazhaya)(?: song| track| paatu| video)(?: podu| play pannu| pannu)?$|^previous$|^go back to (?:the )?previous song$/],
  ["pause", /^(?:pause|nippattu|niruthu)(?: the)?(?: song| music| video| paatu)?(?: pannu)?$|^(?:song|music|video|paatu)(?:-?a|-?va)? (?:pause pannu|nippattu|niruthu)$/],
  ["play", /^(?:play|resume|continue)(?: the)?(?: song| music| video)?(?: pannu)?$|^(?:song|music|paatu)(?:-?a|-?va)? (?:play|resume) pannu$/],
];
const VOLUME_UP = /^(?:turn |increase (?:the )?|raise (?:the )?)?(?:volume|sound)(?: up| increase| adhigam pannu| athigama vai| koottu| kootu| jaasthi pannu| konjam adhigam pannu)$|^increase (?:the )?(?:volume|sound)$/;
const VOLUME_DOWN = /^(?:turn |decrease (?:the )?|lower (?:the )?|reduce (?:the )?)?(?:volume|sound)(?: down| decrease| kammi pannu| korai| koraichu vai| konjam kammi pannu)$|^(?:decrease|lower|reduce) (?:the )?(?:volume|sound)$/;
const VOLUME_MUTE = /^(?:mute|mute (?:the )?(?:phone|sound|volume)|(?:volume|sound) mute pannu|mute pannu)$/;
const VOLUME_UNMUTE = /^(?:unmute|unmute (?:the )?(?:phone|sound|volume)|unmute pannu)$/;
const VOLUME_MAX = /^(?:full volume(?: vai| podu)?|max(?:imum)? volume|volume (?:full|max)(?: pannu| vai)?)$/;
const TORCH = /^(?:turn |switch )?(?:the )?(torch|flash ?light|flash|light)(?:-?a)? (on|off)(?: pannu| panni vidu| please)?$|^(?:turn |switch )(on|off) (?:the )?(torch|flash ?light|flash)$/;
const NAVIGATE = /^(?:navigate|directions?|route|show (?:me )?the way|take me|show route) to (.+)$|^(.+?)\s*-?\s*(?:ku|kku|ukku|ikku) (?:vazhi|route|direction|way|map)(?: kaattu| kaatu| sollu| podu| kaami)?$/;
const ARITHMETIC = /^(?:what is |what's |how much is |calculate )?(-?\d+(?:\.\d+)?) ?(plus|\+|minus|-|into|times|x|\*|multiplied by|divided by|by|\/) ?(-?\d+(?:\.\d+)?)(?: evlo| enna| how much| equals| =)?$/;
const MERIDIEM_REGEX = /\b([ap])\.?\s?m\b\.?/gi;
const WIFI_REGEX = /^(?:open|show|go to)?\s*(?:the\s+)?wi-?fi(?:\s+settings)?$/i;
const BT_REGEX = /^(?:open|show|go to)?\s*(?:the\s+)?bluetooth(?:\s+settings)?$/i;
const DISPLAY_REGEX = /^(?:open|show|go to)?\s*(?:the\s+)?(?:display|brightness)(?:\s+settings)?$/i;

const SEARCH_GOAL_REGEX = /^(?:open\s+([\w ]+?)\s+(?:and\s+|,\s*)?)?(search(?:\s+(?:on\s+|in\s+)?(youtube music|youtube|spotify|swiggy|zomato|blinkit|maps|google(?:\s+maps)?|netflix|play\s+store|chrome))?(?:\s+for)?|find|look\s+up|play|watch)\s+(?:for\s+)?(.+?)(?:\s+(?:on|in)\s+(youtube music|youtube|spotify|swiggy|zomato|blinkit|maps|google(?:\s+maps)?|netflix|play\s+store|chrome))?$/i;
const FOLLOW_UP_ACTION_REGEX = /\b(play|watch|first|tap|click|select|choose|order|add|buy|book|subscribe|download|like|comment|share|scroll)\b/i;
const NON_SEARCH_DESTS = new Set(["home", "shorts", "subscriptions", "library", "history", "settings", "downloads", "profile", "liked", "playlist", "playlists", "video", "song", "music"]);

const PAYMENT_REQUEST = /\b(pay|payment|recharge|upi|gpay|g pay|google pay|phonepe|phone pe|paytm|bhim|bank balance|balance check|(?:electricity|eb|current|water|gas|phone|mobile|credit card) bill|bill (?:pay|kattu|katta))\b|^(?=.*\b(?:send|anuppu|transfer|kudu|bhejo)\b)(?=.*(?:\b(?:rs|rupees?|rupay|rubai|panam|money|paisa|bucks)\b|\u20B9))/i;
const MESSAGE_VERB = /\b(message|msg|text|sollu|tell|bolo|kelu)\b|\bnu\s+anuppu\b/i;
const COMPOUND_PAYMENT = /\b(?:and|then|also|aur|phir)\s+(?:pay|recharge|transfer|send\s+\d|bill)|,\s*(?:pay|recharge|transfer)\b/i;
const BALANCE_QUERY = /\b(?:tell|show|check)\s+(?:me\s+)?(?:my\s+)?(?:bank\s+)?balance\b/i;

const CALL_SCREEN_PACKAGES = new Set([
  "com.android.incallui",
  "com.google.android.dialer",
  "com.android.dialer",
  "com.samsung.android.incallui",
  "com.oplus.incallui",
]);

const MESSAGING_PACKAGES = new Set([
  PACKAGES.WHATSAPP,
  PACKAGES.INSTAGRAM,
  "com.android.mms",
  "com.google.android.apps.messaging",
  "com.samsung.android.messaging",
  PACKAGES.TELEGRAM,
]);

const ALWAYS_CONFIRM_WORDS = [
  "pay", "payment", "payments", "paying", "paid", "buy", "order", "purchase", "checkout",
  "place order", "subscribe", "transfer", "withdraw", "book", "confirm", "delete", "remove",
  "erase", "uninstall", "factory", "donate", "post", "publish",
  "sign out", "log out", "logout", "approve",
  "install", "call", "accept", "allow", "grant",
  "block", "report", "share", "forward", "unsubscribe",
  "recharge", "add money", "money", "rupees", "rs", "upi", "₹",
  "भुगतान", "खरीदें", "हटाएं", "मिटाएं", "पुष्टि", "बुक", "ऑर्डर",
  "अनइंस्टॉल", "लॉग आउट", "साइन आउट",
  "செலுத்து", "பணம் செலுத்து", "வாங்கு", "நீக்கு", "அழி",
  "உறுதிப்படுத்து", "முன்பதிவு",
  "చెల్లించు", "చెల్లింపు", "కొనండి", "తొలగించు", "నిర్ధారించు", "బుక్",
];

const MESSAGE_SEND_WORDS = [
  "send", "reply",
  "भेजें", "जवाब",
  "அனுப்பு", "பதில்",
  "పంపు", "పంపండి", "ప్రత్యుత్తరం",
];

const SAFE_LABELS = new Set([
  "search", "search youtube", "navigate up", "back", "more options", "close",
]);

function escapeRegex(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function buildBoundaryRegex(words) {
  return words.map(
    (w) => new RegExp(`(^|[^\\p{L}\\p{M}])${escapeRegex(w)}([^\\p{L}\\p{M}]|$)`, "iu"),
  );
}

const ALWAYS_REGEX = buildBoundaryRegex(ALWAYS_CONFIRM_WORDS);
const MESSAGE_REGEX = buildBoundaryRegex(MESSAGE_SEND_WORDS);

const DENY_WORDS = new Set([
  "no", "nope", "not", "never", "cancel", "stop", "abort", "deny", "decline", "dont",
  "wait", "wrong", "nahi", "nahin", "mat", "ruko", "galat", "band",
  "kaadu", "kadu", "vaddu", "oddu", "aapu",
  "illa", "illai", "venda", "vendam", "vena", "venam",
  "niruthu", "niruthunga", "thappu",
  "இல்ல", "இல்லை", "வேண்டாம்", "வேணாம்", "நிறுத்து", "நிறுத்துங்க", "ரத்து", "கேன்சல்", "தப்பு",
]);

const ALLOW_WORDS = new Set([
  "allow", "yes", "yeah", "yep", "ok", "okay", "confirm", "send", "proceed",
  "sure", "approve", "haan", "han", "bhejo", "bhej", "theek", "thik",
  "avunu", "pampinchu", "pampu", "sare",
  "aama", "aamaa", "ama", "amaa", "sari", "seri",
  "anuppu", "anuppunga", "pannunga", "panlam",
  "ஆமா", "ஆமாம்", "சரி", "அனுப்பு", "அனுப்புங்க", "பண்ணுங்க", "பண்ணலாம்", "சென்ட்",
]);

const FILLER_WORDS = new Set(["um", "umm", "uh", "uhh", "hmm", "hm", "er", "ah"]);

const REVISE_WORDS = new Set([
  "change", "edit", "say", "tell", "instead", "replace", "rewrite", "write", "type",
  "add", "make", "switch", "actually",
  "maathu", "maathunga", "sollu", "sollunga", "badlu", "badlo", "likho", "bolo", "marche", "cheppu",
  "மாத்து", "மாத்துங்க", "சொல்லு", "சொல்லுங்க",
]);

const STRONG_NEGATIONS = new Set(["dont", "never", "stop", "cancel", "abort"]);
const REPLACE_CUES = new Set(["instead", "replace", "rewrite"]);

const CANCEL_PHRASES = [
  "cancel karo", "cancel pannu", "cancel pannidu", "cancel it", "cancel this",
  "stop it", "stop now", "never send", "dont send", "don't send", "no send",
  "vendam", "venam", "niruthu", "niruthunga", "nahi", "nahin", "ruko", "band",
  "vaddu", "oddu", "aapu", "abort",
  "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "பண்ணாத", "அனுப்பாத",
  "ரத்து", "கேன்சல்", "ஸ்டாப்",
];

const CANCEL_HARD_STOPS = new Set([
  "cancel", "stop", "abort", "vendam", "venam", "vena", "niruthu", "niruthunga",
  "nahi", "nahin", "ruko", "vaddu", "oddu", "aapu", "no", "illa", "illai",
  "வேண்டாம்", "வேணாம்", "வேணா", "நிறுத்து", "நிறுத்துங்க", "இல்ல", "இல்லை",
  "பண்ணாத", "அனுப்பாத", "ரத்து", "கேன்சல்", "ஸ்டாப்",
]);

const CANCEL_ONLY_WORDS = new Set([
  ...CANCEL_HARD_STOPS,
  "nope", "nah", "band", "karo", "pannu", "pannidu", "it", "this", "that", "please", "now", "wait",
]);

const BARE_EDIT_VERBS = new Set([
  "change", "edit", "maathu", "maathunga", "modify", "update", "replace",
  "மாத்து", "மாத்துங்க", "எடிட்", "சேஞ்ச்",
]);

const BARE_EDIT_WORDS = new Set([
  ...BARE_EDIT_VERBS,
  "no", "wait", "actually", "it", "that", "this", "draft", "message", "text", "please", "மெசேஜ்",
]);

const COMMAND_ECHO_WORDS = new Set([
  "message", "msg", "whatsapp", "pannu", "pannunga", "anuppu", "anuppunga",
  "send", "text", "tell", "kelu", "sollu", "sollunga", "bhejo", "pampu",
  "pampinchu", "please", "பண்ணு", "பண்ணுங்க", "அனுப்பு", "அனுப்புங்க",
  "சொல்லு", "சொல்லுங்க", "கேளு", "கேளுங்க", "மெசேஜ்", "வாட்ஸ்அப்",
]);

const FILLER_ONLY_WORDS = new Set([
  "um", "umm", "uh", "uhh", "hmm", "hm", "er", "ah", "ok", "okay", "whatsapp",
  "instagram", "youtube", "telegram", "discord", "settings", "spotify", "chrome",
]);

const TRAILING_WRAPPER_REGEX = /(?:\s*[-\s]*(?:appadinnu|appadi|sollittu|solliduchu|sollunga|sollu|anuppunga|anuppu|kelunga|kelu|pannunga|pannu|pampinchu|pampu|bhejo|message|please|send|saying|அப்படின்னு|சொல்லிட்டு|சொல்லுங்க|சொல்லு|அனுப்புங்க|அனுப்பு|கேளுங்க|கேளு|பண்ணுங்க|பண்ணு))+\s*[.!?]*$/i;
const LEADING_REVISE_REGEX = /^(?:change|edit|replace|rewrite|update|modify|maathu|maathunga|மாத்து|மாத்துங்க)(?:\s+(?:it|that|this|the\s+draft|the\s+message|draft|message|text))?(?:\s+(?:to|as|into|with))?[\s:,-]+/i;
const TRAILING_QUOTATIVE_SUFFIX_REGEX = /(?:\s+nu|-nu|nnu|-?ன்னு|-?னு)\s*$/i;
const SWITCH_CONTACT_CUES = ["send to ", "instead", "message ", "msg ", "tell ", "text "];

export const PLANNER_SYSTEM_PROMPT =
  "You are Maya's planner for an Android voice agent. " +
  "Return ONLY one JSON object and no markdown or extra text. " +
  "Valid shapes:\n" +
  '1) {"type":"reply","spoken":"short natural reply"}\n' +
  '2) {"type":"ask","question":"short question","candidates":["opt1"]}\n' +
  '3) {"type":"run","spoken":"short ack","tasks":[{"goal":"exact task","app":"whatsapp|instagram|youtube|discord|settings|...","contact":"exact name","draft":"clean body"}]}\n' +
  "Quick task objects allowed inside tasks: " +
  '{"quick":"timer","seconds":600}, ' +
  '{"quick":"alarm","hour":7,"minute":30}, ' +
  '{"quick":"settings","action":"wifi|bluetooth|display|settings"}.\n' +
  "Rules:\n" +
  "- Resolve pronouns (him, her, that, it) and edits from <session>.\n" +
  "- When the user wants to message someone and <contacts> is empty or ambiguous and <session> does not resolve it, return type ask instead of guessing.\n" +
  "- When a message request is missing the body, or when the user says only 'change'/'edit'/'maathu' with no new text, return type ask.\n" +
  "- Preserve Tamil/Tanglish, Hindi/Hinglish, or Telugu/Tenglish message text in romanized letters.\n" +
  "- Strip command and quotative wrappers (-nu, appadinnu, sollittu, sollu, anuppu, bhejo, pampu, saying, tell, send) from draft.\n" +
  "- Default 'message' to whatsapp unless SMS, Messages, Instagram, Telegram, Discord, or email is named.\n" +
  "- Keep spoken and question short (under 12 words) in Tanglish or English matching the user.\n" +
  "- Never return a quick action for payments, banking, deletes, or account security.";

export function tokenize(raw) {
  return String(raw || "")
    .toLowerCase()
    .replaceAll("'", "")
    .replaceAll("\u2019", "")
    .split(/[^\p{L}\p{M}\p{N}]+/u)
    .filter(Boolean);
}

function normalizeText(raw) {
  return String(raw || "")
    .toLowerCase()
    .replace(/[.,!?]+$/, "")
    .replace(/\s+/g, " ")
    .trim();
}

function durationSeconds(text) {
  const parts = Array.from(text.matchAll(DURATION_PART_REGEX));
  if (parts.length === 0) return null;
  let total = 0;
  for (const m of parts) {
    const count = Number.parseFloat(m[1]) || 0;
    const unit = m[2].toLowerCase();
    if (unit.startsWith("h")) total += count * 3600;
    else if (unit.startsWith("m")) total += count * 60;
    else total += count;
  }
  return Math.round(total);
}

function formatNumber(val) {
  if (Number.isInteger(val) && Math.abs(val) < 1e12) return String(val);
  return val.toFixed(2).replace(/0+$/, "").replace(/\.$/, "");
}

export function matchQuickIntent(raw) {
  const text = String(raw || "")
    .trim()
    .toLowerCase()
    .replace(/^(?:hey |hi |ok |okay )?maya[,.!]?\s*/, "")
    .replace(/\bplease\b/g, " ")
    .replace(MERIDIEM_REGEX, (_, ap) => `${ap.toLowerCase()}m`)
    .replace(/[,!?]+/g, " ")
    .replace(/\.+\s*$/, "")
    .replace(/\bhalf an hour\b|\bhalf hour\b/g, "30 minutes")
    .replace(/\ban hour\b/g, "1 hour")
    .replace(/\ba minute\b/g, "1 minute")
    .replace(/\s+/g, " ")
    .trim();
  if (!text) return null;
  const question = text.replace(/ maya$/, "").trim();
  if (TIME_QUESTION.test(question)) return { type: "TellTime", date: false };
  if (DATE_QUESTION.test(question)) return { type: "TellTime", date: true };
  for (const [action, re] of MEDIA_PATTERNS) {
    if (re.test(question)) return { type: "Media", action };
  }
  if (VOLUME_UP.test(question)) return { type: "Volume", direction: "up" };
  if (VOLUME_DOWN.test(question)) return { type: "Volume", direction: "down" };
  if (VOLUME_MUTE.test(question)) return { type: "Volume", direction: "mute" };
  if (VOLUME_UNMUTE.test(question)) return { type: "Volume", direction: "unmute" };
  if (VOLUME_MAX.test(question)) return { type: "Volume", direction: "max" };
  const torchMatch = TORCH.exec(question);
  if (torchMatch) {
    const state = torchMatch[2] || torchMatch[3];
    return { type: "Torch", on: state === "on" };
  }
  const arithMatch = ARITHMETIC.exec(question);
  if (arithMatch) {
    const a = Number.parseFloat(arithMatch[1]);
    const b = Number.parseFloat(arithMatch[3]);
    const op = arithMatch[2];
    let word = "";
    let value = 0;
    if (op === "plus" || op === "+") {
      word = "plus";
      value = a + b;
    } else if (op === "minus" || op === "-") {
      word = "minus";
      value = a - b;
    } else if (["into", "times", "x", "*", "multiplied by"].includes(op)) {
      word = "into";
      value = a * b;
    } else if (b === 0) {
      return null;
    } else {
      word = "divided by";
      value = a / b;
    }
    return {
      type: "Answer",
      text: `${formatNumber(a)} ${word} ${formatNumber(b)}, விடை ${formatNumber(value)}.`,
      result: formatNumber(value),
      expr: `${formatNumber(a)} ${op} ${formatNumber(b)}`,
    };
  }
  const navMatch = NAVIGATE.exec(question);
  if (navMatch) {
    const place = (navMatch[1] || navMatch[2] || "").trim().replace(/^the\s+/, "").trim();
    if (place.length >= 2 && place.length <= 80 && !BLOCK_QUICK_REGEX.test(place)) {
      return { type: "Navigate", place };
    }
  }
  if (BLOCK_QUICK_REGEX.test(text)) return null;

  if (text.includes("timer") && !text.includes(" in ")) {
    const stripped = text
      .replace(new RegExp(DURATION_PART_REGEX.source, "gi"), "")
      .replace(/\b(set|start|put|make|add|create|a|an|me|the|for|of|timer|please)\b/g, "")
      .trim();
    const totalSeconds = durationSeconds(text);
    if (totalSeconds !== null && stripped === "" && totalSeconds >= 1 && totalSeconds <= 86400) {
      return { type: "SetTimer", seconds: totalSeconds, label: "Maya timer" };
    }
  }

  const relMatch = RELATIVE_ALARM_REGEX.exec(text);
  if (relMatch) {
    const span = relMatch[1] || relMatch[2] || "";
    const rest = span
      .replace(new RegExp(DURATION_PART_REGEX.source, "gi"), "")
      .replace(/\b(and|from now)\b/g, "")
      .trim();
    const seconds = durationSeconds(span);
    if (seconds !== null && rest === "" && seconds >= 60 && seconds <= 86400) {
      return { type: "SetAlarmIn", seconds, label: "Maya alarm" };
    }
  }

  const alarmMatch = ALARM_REGEX.exec(text) || WAKE_AT_REGEX.exec(text);
  if (alarmMatch) {
    let hour = Number.parseInt(alarmMatch[1] || alarmMatch[4], 10);
    const minute = Number.parseInt(alarmMatch[2] || alarmMatch[5] || "0", 10);
    const meridiem = (alarmMatch[3] || alarmMatch[6] || "").toLowerCase();
    if (Number.isFinite(hour)) {
      if (meridiem === "pm" && hour >= 1 && hour <= 11) hour += 12;
      if (meridiem === "am" && hour === 12) hour = 0;
      if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
        return { type: "SetAlarm", hour, minute, label: "Maya alarm" };
      }
    }
  }

  if (WIFI_REGEX.test(text)) return { type: "OpenSettings", action: "android.settings.WIFI_SETTINGS", summary: "Opened Wi-Fi settings" };
  if (BT_REGEX.test(text)) return { type: "OpenSettings", action: "android.settings.BLUETOOTH_SETTINGS", summary: "Opened Bluetooth settings" };
  if (DISPLAY_REGEX.test(text)) return { type: "OpenSettings", action: "android.settings.DISPLAY_SETTINGS", summary: "Opened Display settings" };
  if (["settings", "open settings", "go to settings"].includes(text)) {
    return { type: "OpenSettings", action: "android.settings.SETTINGS", summary: "Opened Settings" };
  }
  return null;
}

export function buildDeepLink(pkg, action, query) {
  const q = String(query || "").trim().replace(/\s+/g, " ").slice(0, 200);
  if (!q) return null;
  if (action === "SEARCH" && !SEARCH_APPS.has(pkg)) return null;
  if (action === "ENTITY" && !ENTITY_APPS.has(pkg)) return null;
  const e = encodeURIComponent(q);
  if (action === "SEARCH") {
    switch (pkg) {
      case PACKAGES.SWIGGY: return { action: "VIEW", pkg, uri: `https://www.swiggy.com/search?query=${e}`, webUrl: `https://www.swiggy.com/search?query=${e}`, label: "Swiggy" };
      case PACKAGES.ZOMATO: return { action: "VIEW", pkg, uri: `https://www.zomato.com/search?q=${e}`, webUrl: `https://www.zomato.com/search?q=${e}`, label: "Zomato" };
      case PACKAGES.BLINKIT: return { action: "VIEW", pkg, uri: `https://blinkit.com/s/?q=${e}`, webUrl: `https://blinkit.com/s/?q=${e}`, label: "Blinkit" };
      case PACKAGES.UBER: {
        const u = `https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff%5Bformatted_address%5D=${e}`;
        return { action: "VIEW", pkg, uri: u, webUrl: u, label: "Uber" };
      }
      case PACKAGES.SPOTIFY: return { action: "VIEW", pkg, uri: `https://open.spotify.com/search/${e}`, webUrl: `https://open.spotify.com/search/${e}`, label: "Spotify" };
      case PACKAGES.YOUTUBE:
      case PACKAGES.YOUTUBE_MORPHE: return { action: "VIEW", pkg, uri: `https://www.youtube.com/results?search_query=${e}`, webUrl: `https://www.youtube.com/results?search_query=${e}`, label: "YouTube" };
      case PACKAGES.YOUTUBE_MUSIC: return { action: "VIEW", pkg, uri: `https://music.youtube.com/search?q=${e}`, webUrl: `https://music.youtube.com/search?q=${e}`, label: "YouTube Music" };
      case PACKAGES.NETFLIX: return { action: "VIEW", pkg, uri: `https://www.netflix.com/search?q=${e}`, webUrl: `https://www.netflix.com/search?q=${e}`, label: "Netflix" };
      case PACKAGES.MAPS: return { action: "VIEW", pkg, uri: `geo:0,0?q=${e}`, webUrl: `https://www.google.com/maps/search/?api=1&query=${e}`, label: "Google Maps" };
      case PACKAGES.PLAY_STORE: return { action: "VIEW", pkg, uri: `market://search?q=${e}&c=apps`, webUrl: `https://play.google.com/store/search?q=${e}&c=apps`, label: "Play Store" };
      case PACKAGES.CHROME:
      case PACKAGES.GOOGLE_APP: return { action: "WEB_SEARCH", pkg, uri: `https://www.google.com/search?q=${e}`, webUrl: `https://www.google.com/search?q=${e}`, label: "Google" };
      default: return null;
    }
  }
  if (pkg === PACKAGES.MAPS) {
    return {
      action: "VIEW",
      pkg,
      uri: `google.navigation:q=${e}`,
      webUrl: `https://www.google.com/maps/dir/?api=1&destination=${e}`,
      label: "Google Maps",
    };
  }
  return null;
}

function findAlias(text) {
  const clean = String(text || "").toLowerCase().trim();
  if (!clean) return null;
  for (const item of APP_ALIASES) {
    for (const name of item.names) {
      const re = new RegExp(`(^|[^a-z0-9])${escapeRegex(name)}([^a-z0-9]|$)`, "i");
      if (re.test(clean)) return item;
    }
  }
  return null;
}

export function deriveSearchDeepLink(raw) {
  const clean = String(raw || "")
    .trim()
    .replace(/^(?:hey |hi |ok |okay )?maya[,.!]?\s*/i, "")
    .replace(/[.!?]+$/, "")
    .trim();
  const match = SEARCH_GOAL_REGEX.exec(clean);
  if (!match) return null;
  const appHint = match[1] || match[3] || match[5] || "";
  const verb = (match[2] || "").toLowerCase();
  const query = (match[4] || "").trim().replace(/^["']|["']$/g, "");
  if (!query || NON_SEARCH_DESTS.has(query.toLowerCase())) return null;
  const alias = findAlias(appHint) || findAlias(clean);
  if (!alias) return null;
  const spec = buildDeepLink(alias.pkg, "SEARCH", query);
  if (!spec) return null;
  const isPureSearch =
    (verb.startsWith("search") || verb === "find" || verb.startsWith("look")) &&
    !FOLLOW_UP_ACTION_REGEX.test(clean.replace(/^(?:open\s+[\w ]+?\s+(?:and\s+|,\s*)?)?(?:search|find|look\s+up)/i, ""));
  return { ...spec, query, isPureSearch };
}

export function isPaymentRequest(transcript) {
  const text = String(transcript || "").trim();
  if (!text || !PAYMENT_REQUEST.test(text)) return false;
  if (BALANCE_QUERY.test(text) || COMPOUND_PAYMENT.test(text)) return true;
  const msgHit = MESSAGE_VERB.exec(text);
  const payHit = PAYMENT_REQUEST.exec(text);
  if (msgHit && payHit && msgHit.index < payHit.index) return false;
  return true;
}

function viewIdShortName(viewId) {
  if (!viewId) return "";
  return viewId.split("/").pop().replace(/[_-]/g, " ").trim();
}

function matchesWords(patterns, label, viewIdText) {
  return patterns.some((re) => re.test(label) || re.test(viewIdText));
}

export function reasonToConfirm(target, prismRiskScore = null, prismThreshold = 0.65) {
  if (!target) return "Allow an unlabeled screen tap?";
  const label = String(target.label || "").trim();
  const viewIdText = viewIdShortName(target.viewId);
  const contact = String(target.activeContact || "").trim();
  const fmt = () => {
    const shortLabel = label.replaceAll("\n", " ").trim().slice(0, 48);
    if (shortLabel && contact) return `Allow tap on "${shortLabel}" for ${contact}?`;
    if (shortLabel) return `Allow tap on "${shortLabel}"?`;
    if (contact) return `Allow unlabeled action in chat with ${contact}?`;
    return `Allow unlabeled ${target.role || "item"} tap?`;
  };
  if (CALL_SCREEN_PACKAGES.has(target.packageName)) return fmt();
  if (!label) return fmt();
  if (matchesWords(ALWAYS_REGEX, label, viewIdText)) return fmt();
  if (matchesWords(MESSAGE_REGEX, label, viewIdText)) return fmt();
  if (SAFE_LABELS.has(label.toLowerCase())) return null;
  if (prismRiskScore === null || !(prismRiskScore < prismThreshold)) return fmt();
  return null;
}

export function parseVoiceReply(raw) {
  const tokens = tokenize(raw);
  if (tokens.length === 0) return "UNKNOWN";
  if (tokens.some((t) => DENY_WORDS.has(t))) return "DENY";
  if (tokens.some((t) => ALLOW_WORDS.has(t))) return "ALLOW";
  return "UNKNOWN";
}

export function parseConfirm(raw, allowRevise = false) {
  const clean = String(raw || "").trim();
  const tokens = tokenize(clean);
  if (tokens.length === 0 || tokens.every((t) => FILLER_WORDS.has(t))) {
    return { type: "Deny" };
  }
  const hasReviseCue = tokens.some((t) => REVISE_WORDS.has(t));
  const nonControlCount = tokens.filter(
    (t) => !DENY_WORDS.has(t) && !ALLOW_WORDS.has(t) && !FILLER_WORDS.has(t),
  ).length;
  const hasStrongNegation = tokens.some((t) => STRONG_NEGATIONS.has(t));
  const hasReplaceCue = tokens.some((t) => REPLACE_CUES.has(t));
  if (allowRevise && hasReviseCue && nonControlCount >= 1 && (!hasStrongNegation || hasReplaceCue)) {
    return { type: "Revise", utterance: clean };
  }
  return parseVoiceReply(clean) === "ALLOW" ? { type: "Approve" } : { type: "Deny" };
}

export function isCancelOrStop(raw) {
  const clean = normalizeText(raw);
  if (!clean) return false;
  if (CANCEL_PHRASES.some((p) => clean === p || clean.startsWith(`${p} `) || clean.endsWith(` ${p}`))) {
    return true;
  }
  const tokens = tokenize(clean);
  if (tokens.length === 0) return false;
  return tokens.some((t) => CANCEL_HARD_STOPS.has(t)) && tokens.every((t) => CANCEL_ONLY_WORDS.has(t));
}

export function isBareEdit(raw) {
  const tokens = tokenize(raw);
  if (tokens.length === 0) return false;
  return tokens.some((t) => BARE_EDIT_VERBS.has(t)) && tokens.every((t) => BARE_EDIT_WORDS.has(t));
}

export function isStutterOrGarbage(raw) {
  const tokens = tokenize(raw);
  if (tokens.length === 0) return true;
  if (tokens.every((t) => FILLER_ONLY_WORDS.has(t))) return true;
  if (tokens.length >= 2 && new Set(tokens).size === 1 && tokens[0].length <= 12) return true;
  return false;
}

export function stripMessageWrappers(raw) {
  let s = String(raw || "").trim().replace(/^["'\u201C\u201D]+|["'\u201C\u201D]+$/g, "").trim();
  if (!s) return "";
  const endsWithQuestion = s.endsWith("?");
  s = s.replace(/[.!]+$/, "").trim();
  for (let i = 0; i < 3; i += 1) {
    const next = s.replace(TRAILING_WRAPPER_REGEX, "").trim();
    if (next !== s) s = next.replace(/[.!]+$/, "").trim();
  }
  s = s.replace(TRAILING_QUOTATIVE_SUFFIX_REGEX, "").trim();
  s = s.replace(/[,;:]+$/, "").trim();
  if (!s) return "";
  return endsWithQuestion && !s.endsWith("?") ? `${s}?` : s;
}

export function stripLeadingRecipient(draft, contact) {
  const clean = String(draft || "").trim();
  const name = String(contact || "").trim();
  if (!clean || name.length < 2) return clean;
  const re = new RegExp(`^${escapeRegex(name)}(?:[-\\s]?(?:kku|ku|kitta|kita|ke|ko|க்கு|கு|உக்கு|கிட்ட|ஓட))?[:\\-,\\s]+(.+)$`, "i");
  const m = re.exec(clean);
  return m && m[1].trim() ? m[1].trim() : clean;
}

export function looksLikeCommandEcho(draft, utterance, contact) {
  const cleanDraft = normalizeText(draft);
  if (!cleanDraft) return true;
  const draftTokens = tokenize(cleanDraft);
  if (draftTokens.length === 0) return true;
  const contactLower = String(contact || "").toLowerCase().trim();
  const nonEcho = draftTokens.filter(
    (tok) =>
      !COMMAND_ECHO_WORDS.has(tok) &&
      (!contactLower || (tok !== contactLower && !tok.startsWith(contactLower))),
  );
  if (nonEcho.length === 0) return true;
  const cleanUtt = normalizeText(utterance);
  const echoCues = new Set([
    "message", "msg", "whatsapp", "pannu", "pannunga", "anuppu", "anuppunga",
    "மெசேஜ்", "வாட்ஸ்அப்", "பண்ணு", "பண்ணுங்க", "அனுப்பு", "அனுப்புங்க",
    "சொல்லு", "சொல்லுங்க", "கேளு", "கேளுங்க",
  ]);
  if (cleanDraft === cleanUtt && draftTokens.some((t) => echoCues.has(t))) return true;
  return false;
}

export function matchDemoContacts(raw, contacts = DEMO_CONTACTS) {
  const tokens = tokenize(raw);
  return contacts.filter((name) => {
    const low = name.toLowerCase();
    return tokens.includes(low);
  });
}

export function reduceFlow(state, utterance, matchedContacts = []) {
  const clean = String(utterance || "").trim();
  if (isCancelOrStop(clean)) return { type: "CancelAndReset" };
  if (state.type === "Idle" || state.type === "ClarifyingPlan") {
    return { type: "Plan", utterance: clean };
  }
  if (state.type === "EditingDraft") {
    if (isBareEdit(clean)) {
      const question = "Enna maathanum?";
      return state.clarifyLeft <= 0
        ? { type: "NeedsInput", question }
        : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
    }
    if (isStutterOrGarbage(clean)) {
      const question = "Puriyala, message-ah thirumba sollunga.";
      return state.clarifyLeft <= 0
        ? { type: "NeedsInput", question }
        : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
    }
    const lower = normalizeText(clean);
    const wantsSwitch =
      matchedContacts.length === 1 &&
      SWITCH_CONTACT_CUES.some((cue) => lower.includes(cue)) &&
      matchedContacts[0].toLowerCase() !== state.contact.toLowerCase();
    if (wantsSwitch) {
      return { type: "RunMessage", contact: matchedContacts[0], draft: state.oldDraft, app: state.app };
    }
    const cleaned = stripMessageWrappers(clean.replace(LEADING_REVISE_REGEX, ""));
    if (!cleaned || isStutterOrGarbage(cleaned)) {
      const question = "Puriyala, message-ah thirumba sollunga.";
      return state.clarifyLeft <= 0
        ? { type: "NeedsInput", question }
        : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
    }
    return { type: "RunMessage", contact: state.contact, draft: cleaned, app: state.app };
  }
  if (state.type === "DraftingMessage") {
    if (!state.contact) {
      if (matchedContacts.length !== 1) {
        const question = matchedContacts.length > 1
          ? `Endha contact? (${matchedContacts.slice(0, 3).join(" / ")})`
          : "Yaarukku anuppanum?";
        return state.clarifyLeft <= 0
          ? { type: "NeedsInput", question }
          : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
      }
      const resolved = matchedContacts[0];
      if (!state.draft) {
        const question = "Enna message anuppanum?";
        return state.clarifyLeft <= 0
          ? { type: "NeedsInput", question }
          : { type: "Ask", nextState: { ...state, contact: resolved, clarifyLeft: state.clarifyLeft - 1 }, question };
      }
      return { type: "RunMessage", contact: resolved, draft: state.draft, app: state.app };
    }
    if (!state.draft) {
      if (isStutterOrGarbage(clean)) {
        const question = "Puriyala, enna message anuppanum?";
        return state.clarifyLeft <= 0
          ? { type: "NeedsInput", question }
          : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
      }
      const cleaned = stripMessageWrappers(clean.replace(LEADING_REVISE_REGEX, ""));
      if (!cleaned || looksLikeCommandEcho(cleaned, clean, state.contact)) {
        const question = "Enna message anuppanum?";
        return state.clarifyLeft <= 0
          ? { type: "NeedsInput", question }
          : { type: "Ask", nextState: { ...state, clarifyLeft: state.clarifyLeft - 1 }, question };
      }
      return { type: "RunMessage", contact: state.contact, draft: cleaned, app: state.app };
    }
    return { type: "RunMessage", contact: state.contact, draft: state.draft, app: state.app };
  }
  return { type: "Plan", utterance: clean };
}

export function gatePlannedMessage(task, originalUtterance, matchedContacts, clarifyLeft = DEFAULT_CLARIFY_LEFT) {
  const contact = (task.contact && task.contact.trim()) || (matchedContacts.length === 1 ? matchedContacts[0] : null);
  const rawDraft = String(task.draft || "").trim();
  const cleanedDraft = stripLeadingRecipient(stripMessageWrappers(rawDraft), contact);
  const validDraft = cleanedDraft && !looksLikeCommandEcho(cleanedDraft, originalUtterance, contact) ? cleanedDraft : null;
  const app = (task.app && task.app.trim()) || "whatsapp";
  if (!contact) {
    return clarifyLeft <= 0
      ? { type: "NeedsInput", question: "Yaarukku anuppanum?" }
      : { type: "Ask", nextState: { type: "DraftingMessage", contact: null, draft: validDraft, app, clarifyLeft: clarifyLeft - 1 }, question: "Yaarukku anuppanum?" };
  }
  if (!validDraft) {
    return clarifyLeft <= 0
      ? { type: "NeedsInput", question: "Enna message anuppanum?" }
      : { type: "Ask", nextState: { type: "DraftingMessage", contact, draft: null, app, clarifyLeft: clarifyLeft - 1 }, question: "Enna message anuppanum?" };
  }
  return { type: "RunMessage", contact, draft: validDraft, app };
}

export function extractLocalMessageIntent(raw, contacts = DEMO_CONTACTS) {
  const clean = String(raw || "").trim().replace(/^(?:hey |hi |ok |okay )?maya[,.!]?\s*/i, "").trim();
  const lower = clean.toLowerCase();
  const hasMsgCue = /\b(send|message|msg|text|whatsapp|tell|ping|anuppu|anuppunga|sollu|sollunga|bhejo|pampu)\b|அனுப்பு|சொல்லு|மெசேஜ்/i.test(lower);
  if (!hasMsgCue) return null;
  const matched = matchDemoContacts(clean, contacts);
  const contact = matched.length === 1 ? matched[0] : null;
  let draft = "";
  const mSendTo = /^(?:send|text|whatsapp|ping)\s+(.+?)\s+to\s+([a-z\u0B80-\u0BFF]+)(?:\s+on\s+whatsapp)?$/i.exec(clean);
  const mMsgNameBody = /^(?:send\s+(?:a\s+)?)?(?:message|msg|text|whatsapp|tell|ping)\s+(?:to\s+)?([a-z\u0B80-\u0BFF]+)(?:\s+(?:saying|that|:|-))?\s+(.+)$/i.exec(clean);
  const mTanglish = /^([a-z\u0B80-\u0BFF]+)\s*-?\s*(?:ku|kku|kitta|kita|க்கு|கிட்ட)\s+(.+)$/i.exec(clean);
  if (mSendTo) {
    draft = mSendTo[1];
  } else if (mTanglish) {
    draft = mTanglish[2];
  } else if (mMsgNameBody) {
    draft = mMsgNameBody[2];
  }
  draft = stripLeadingRecipient(stripMessageWrappers(draft), contact);
  if (draft && looksLikeCommandEcho(draft, clean, contact)) draft = "";
  return {
    goal: clean,
    app: "whatsapp",
    contact,
    draft,
    matched,
  };
}

export function buildUserPrompt(utterance, sessionSummary, matchedContacts, foregroundPackage = "launcher") {
  const contacts = matchedContacts.length === 0 ? "none" : matchedContacts.join(", ");
  return (
    `<utterance>\n${String(utterance || "").trim()}\n</utterance>\n` +
    `<session>\n${sessionSummary || "none"}\n</session>\n` +
    `<contacts>\n${contacts}\n</contacts>\n` +
    `<foreground>\n${foregroundPackage}\n</foreground>`
  );
}

function extractFirstJsonObject(raw) {
  const cleaned = String(raw || "")
    .trim()
    .replace(/^```(?:json|JSON)?/, "")
    .replace(/```$/, "")
    .trim();
  const start = cleaned.indexOf("{");
  if (start < 0) return null;
  let depth = 0;
  let inString = false;
  let escaped = false;
  for (let i = start; i < cleaned.length; i += 1) {
    const c = cleaned[i];
    if (inString) {
      if (escaped) escaped = false;
      else if (c === "\\") escaped = true;
      else if (c === '"') inString = false;
      continue;
    }
    if (c === '"') inString = true;
    else if (c === "{") depth += 1;
    else if (c === "}") {
      depth -= 1;
      if (depth === 0) return cleaned.slice(start, i + 1);
    }
  }
  return null;
}

export function parsePlanDecision(raw) {
  const jsonText = extractFirstJsonObject(raw);
  if (!jsonText) return null;
  let obj;
  try {
    obj = JSON.parse(jsonText);
  } catch {
    return null;
  }
  const type = String(obj.type || "").trim().toLowerCase();
  if (type === "reply") {
    const spoken = String(obj.spoken || "").trim();
    return spoken ? { type: "reply", spoken } : null;
  }
  if (type === "ask") {
    const question = String(obj.question || "").trim();
    if (!question) return null;
    const candidates = Array.isArray(obj.candidates)
      ? obj.candidates.map((x) => String(x || "").trim()).filter(Boolean).slice(0, 5)
      : [];
    return { type: "ask", question, candidates };
  }
  if (type === "quick") {
    const quick = parseQuickObj(obj);
    if (!quick) return null;
    return { type: "run", spoken: String(obj.spoken || "").trim(), tasks: [{ quick }] };
  }
  if (type === "run" && Array.isArray(obj.tasks)) {
    const tasks = obj.tasks
      .map((item) => {
        if (!item || typeof item !== "object") return null;
        const quick = parseQuickObj(item);
        if (quick) return { quick };
        const goal = String(item.goal || "").trim();
        const app = String(item.app || "").trim() || null;
        const contact = String(item.contact || "").trim() || null;
        const draft = String(item.draft || "").trim() || null;
        if (!goal && contact && draft) {
          return { goal: `Message ${contact} on ${app || "whatsapp"}: ${draft}`, app: app || "whatsapp", contact, draft };
        }
        return goal ? { goal, app, contact, draft } : null;
      })
      .filter(Boolean);
    return tasks.length ? { type: "run", spoken: String(obj.spoken || "").trim(), tasks } : null;
  }
  return null;
}

function parseQuickObj(obj) {
  const q = String(obj.quick || "").trim().toLowerCase();
  if (q === "timer") {
    const seconds = Number.parseInt(obj.seconds, 10);
    return seconds >= 1 && seconds <= 86400 ? { type: "SetTimer", seconds, label: "Maya timer" } : null;
  }
  if (q === "alarm") {
    const hour = Number.parseInt(obj.hour, 10);
    const minute = Number.parseInt(obj.minute ?? 0, 10);
    return hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59
      ? { type: "SetAlarm", hour, minute, label: "Maya alarm" }
      : null;
  }
  if (q === "settings") {
    const action = String(obj.action || "").trim().toLowerCase();
    if (action === "wifi" || action === "wi-fi") return { type: "OpenSettings", action: "android.settings.WIFI_SETTINGS", summary: "Opened Wi-Fi settings" };
    if (action === "bluetooth" || action === "bt") return { type: "OpenSettings", action: "android.settings.BLUETOOTH_SETTINGS", summary: "Opened Bluetooth settings" };
    if (action === "display" || action === "brightness") return { type: "OpenSettings", action: "android.settings.DISPLAY_SETTINGS", summary: "Opened Display settings" };
    if (action === "settings" || action === "main") return { type: "OpenSettings", action: "android.settings.SETTINGS", summary: "Opened Settings" };
  }
  return null;
}
