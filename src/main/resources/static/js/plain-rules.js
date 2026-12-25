// 원문을 처음 보는 사람이 읽을 글로 고른다. 화면(DOM) · 서버와 상관없는 계산만 둔다. 배경: docs/decisions.md D-072
//
//   ChajagaPlain.conditions(list, original, ages) → { show: [글], raws: [show 의 원문], hidden: 수, skipped: [문장], held: [문장] }
//     list     문장 또는 { text, keep: 조건이 확실하니 빼지 않는다, own: 우리가 쓴 글이라 그대로 보인다 }
//     original 문장들이 나온 원문. 앞에 "다음 중 하나" 같은 말이 있었는지 본다
//     ages     넣은 나이와 이미 맞춰 본 정책의 나이들 [19, 34]. 같은 나이만 적힌 문장은 다시 묻지 않는다
//     show     그대로 물어도 되는 신청자의 조건(짧고 혼자 읽어도 뜻이 통하는 것). 최대 3개
//     hidden   조건이거나 조건일 수 있는데 보이지 못한 문장의 수. 0 이 아니면 '신청할 수 있어 보여요'라고 하지 않는다
//     skipped  신청자의 조건이 아니라서 뺀 문장(지급 · 상환 · 절차 · 제출 안내)
//   ChajagaPlain.skippable(문장)    신청자의 조건이 아닌가
//   ChajagaPlain.split(text)       원문 칸 → 문장들
//   ChajagaPlain.amounts(text)     "보증금 최대 4,500만원 이내, 월세금 최대 1,200만원" → 한 줄에 하나씩. 나눌 수 없으면 [text]
//   ChajagaPlain.money(card, title) → { label, lines, period } 대출이면 '빌릴 수 있는 금액' · '대출 기간'
//   ChajagaPlain.documents(text)   → { items, more: "ask" 더 요구할 수 있음 · "etc" 예로 든 목록 · null, elsewhere: 공고문에만 있음 }. 안전하게 나눌 수 없으면 null(원문 그대로 보인다)
//   ChajagaPlain.papersIn(text)    다른 칸(신청 방법)의 글에 "제출서류: …"가 있는가
//   ChajagaPlain.sameDocument(이름, 사전) → 이름이 똑같은 사전 항목. 없으면 null
//   ChajagaPlain.offline(method, modes) → { label: "방문" · "우편" · "방문 · 우편" | null, only: 온라인 신청이 없는가 }
//
// 원칙: 확실한 것만 빼고 확실한 것만 보인다. 애매한 문장은 hidden 으로 세어 공고문에서 확인하게 한다.
(function (global) {
  "use strict";

  const MAX = 3, LONG = 42;
  const MARKER = /^[\s"“”'\\]*(?:(?:[□■◆▣▶▷ㅇㅁ○◦●∘ο❍❏◎☞·•∙‧․⁃▸‣￭\-–—*※✓✔➢◇∎⦁?\u00ad]+|o (?=[가-힣\d])|[①-⑳❶-❿➀-➓]|\(?\d{1,2}[.)](?!\d)|\(\d{1,2}\)|[가-하][.)])\s*)+/;

  function strip(sentence) {
    return sentence.replace(MARKER, "").replace(/\\+/g, "").replace(/\s+/g, " ").trim().replace(/[.,;]+$/, "").trim();
  }

  // 화면의 원문 목록(parts.js lines)과 같은 자리에서 나눈다
  function split(text) {
    return (text || "").split("\n").map(function (raw) { return raw.split(/(?<=[가-힣)]\.)\s+(?=\S)|\s+(?=[①-⑳□■○◦●※▶])/); }).flat()
      .map(function (s) { return s.trim(); }).filter(function (s) { return (s.match(/[\p{L}\p{N}]/gu) || []).length >= 2; });
  }

  // ---- 자격 조건 ----------------------------------------------------------------

  // 신청을 막거나 대상을 정하는 말. 이런 말이 있으면 아래 규칙에 걸려도 빼지 않는다
  const LIMITS = /제외(?!하고)|불가|불가능|제한(?! ?없)|금지|할 수 없|한함|한하여|한정|해야|하여야|필수|이상인|이하인|이내인|미만인|(?:신청|지원|참여|모집) ?(?:대상|자격)|대상자|소지|보유|거주|재학|재직|무주택|미취업|동의|요건|주민등록|주소|둔 ?자/;
  const HARD = /제외(?!하고)|불가|금지|한함|한하여|한정|해야|하여야|필수|(?:인|한|된|는|할) ?자(?:$|[^가-힣])/;
  const MEASURE = /\d ?세|이상|이하|미만|이내|초과|거주|소득|출생/;
  const INNER = /\([^()]*\)|\[[^\[\]]*\]/g;
  // 신청한 뒤의 일 · 받는 방법 · 갚는 방법. 신청자가 어떤 사람인지와 상관없다
  const AFTER = /실업인정 ?차수|대출 ?실행 ?후|약정일|기한의 이익|(?:만기 ?)?일시 ?상환|원리금|분할 ?상환|상환 ?(?:방법|방식|기간)|납입 ?한도|대출 ?한도에서|통장으로 지급|계좌로 (?:지급|입금)|매월 .{0,14}지급|지급 ?(?:방법|방식|시기|절차|일)|월세금 ?지급|심사 ?(?:절차|방법|후)|(?:선정|선발) ?(?:절차|방법|결과)|결과 ?발표|개별 ?(?:통보|연락|안내)|예산 ?(?:소진|범위|상황)|선착순|조기 ?마감/;
  // 신청자가 갖출 조건이 아니라 내는 방법 · 물어볼 곳
  const PAPER = /(?:서류|증빙|신청서|동의서|확인서|증명서|서식|양식|원본|사본)[^.]{0,24}(?:제출|첨부|지참|작성|업로드)(?:$|[^가-힣]| ?(?:필요|바랍니다|하세요|요망|서류|해야|하여야|합니다|바람))|^(?:제출|구비|증빙) ?서류|(?:문의|연락처|전화|홈페이지|누리집) ?[:：]|^접수 ?(?:방법|기간|처)|^신청 ?(?:방법|기간|기한|절차)/;
  const OPEN = /^(?:[^:：]{0,12}[:：] ?)?(?:(?:신청일|공고일|현재)? ?(?:학력|경력|전공|소득|재산|나이|연령|성별|지역|거주지|자격|외국어|취업 ?여부)[\s·,및/]*)+(?:기준)?[은는이]? ?(?:등 ?)?(?:무관|제한 ?없음|제한 ?없이 누구나|제한 ?없|상관 ?없음|관계 ?없음)(?:$|[^가-힣])/;
  const PREFER = /우대(?!형)|가점|가산점|우선 ?(?:선발|선정|지원|순위)/;
  const SERVICE = /(?:제공|운영|추진|도모|지원|모집|환급)$/;
  const HEADING = /^[<\[【(]?\s*(?:[\d.]+\s*)?(?:(?:지원|신청|사업|참여|참가|모집|이용|선정|응시|입주|교육|채용|공통|필수|기본|세부|대상자?|청년|추가)\s*)*(?:대상자?|자격|요건|조건|기준|사항|공통|필수|자격 ?요건|자격 ?기준|응시자격 공통)(?:\s*(?:및|·|,)\s*(?:대상|자격|요건|조건|기준|내용))?\s*[>\]】)]?\s*[:：]?$/;
  const EMPTY = /^(?:해당 ?(?:사항)? ?없음|없음|제한 ?없음|미정|추후 ?공지|상이)$/;

  // 아래 줄들이 '모두'가 아니라 '하나만' 맞으면 되거나, 특정 유형에만 걸린다는 말. 뒤의 문장은 혼자 떼어 물을 수 없다
  const EITHER = /어느 ?하나|하나 ?(?:이상|에|의|만|를|라도)|한 ?가지|중 ?(?:1|택|한|하나)|[1-9]개 이상|다음 각|또는$|우선 ?순위|[1-9]순위|택 ?1|\d ?유형|유형 ?[ⅠⅡ\d]|[ⅠⅡ] ?유형/;
  // 다른 글을 봐야 알 수 있는 문장 · 어려운 말
  const REFERS = /아래|다음|상기|위의|위 |동일|각 호|호의|항을|별표|붙임|별첨|첨부|참고|참조|공고문|모집요강|홈페이지|누리집|서식|단서|\*|※|본 사업|해당 (?:요건|사업|기준)|요건을|기준을|기준 ?(?:충족|부합)|자격요건|or/;
  const JARGON = /제\s?\d+\s?(?:조|항|호)|법률|시행령|규정|결격|피보험|차주|채권|준용|통산|산정|가액|전전년도|소명|익월|기산|역산|도래|소급|직계|비속|존속|귀책|수탁|관할|영위|득한|필[한하]|상용직|단위 ?기간|HRD|DB|평점|차상위|업력|위촉|비위|면직|규칙|고시|조례|특례/;
  const EXCEPTION = /^(?:단|다만|또한|그리고|및|또는|혹은|예외|예\)|예시)[,\s:]|(?:단|다만),/;
  const PERSON = /(?:자|분|사람|청년|학생|재학생|휴학생|졸업생|대학생|대학원생|기업|업체|가구|세대|세대주|세대원|여성|남성|부부|농업인|어업인|예술인|장애인|군인|장병|시민|군민|구민|도민|주민|국민|소상공인|임산부|산모|가정|부모|구성원)$/;
  const STATE = /(?:거주|이하|이상|이내|미만|초과|소지|보유|면제|재학|재직|무주택|미취업|(?:근무|출근|입사|임용)(?:이|가)? ?가능|가입|등록|이수|졸업|수료|미혼|기혼|경과)(?: ?(?:중|필수|상태|예정|함|해야 함|하여야 함|할 것))?$/;
  // 앞에 붙은 이름. 조건의 종류면 떼거나 남기고, 아니면("간호사: …") 특정 유형의 조건이라 묻지 않는다
  const LABEL = /^([^:：]{1,14}?)\s*[:：]\s*/;
  const ROLE = /^(?:(?:지원|신청|사업|참여|참가|모집|응시|입주|필요|공통|기본)? ?(?:대상자?|자격|요건|조건))$/;
  const KIND = /^(?:거 ?주 ?지?(?: ?(?:요건|기준|조건|지역))?|주소지?|지역|나이|연령|소득|재산|자산|학력|병역|취업 ?상태|국적|혼인|주택|졸업|(?:연령|소득|재산|자산|학력|거주) ?(?:기준|요건|조건))$/;
  // 같은 것을 정하는 조건이 둘이면 하나만 맞으면 되는 목록일 수 있다("근로자" · "1인 사업자")
  const SUBJECT = [/소득(?!활동)/, /거주|주소|주민등록/, /근로자|재직자|사업자|창업자|구직자|미취업|농업인|어업인|예술인|기업|업체|프리랜서|소득활동/, /면허|자격증|전문의|의사|간호사/, /학사|석사|박사|졸업|재학|학생|전공/, /경력/, /보증금|전용면적/];

  // "실업급여 수급자 제외" → "실업급여 수급자가 아님". '모두 해당하나요?'에 '네'라고 답할 수 있는 글로만 바꾼다
  function positive(text) {
    const m = /^([^:：,·/]{2,26}?(?:자|생|인|가구|기업|세대|직원|공무원|업체))(?:은|는|의 경우)? ?(?:(?:지원|신청|참여|선정|모집)? ?(?:대상)?(?:에서)? ?제외|(?:지원|신청|참여) ?불가)(?:됨|함)?$/.exec(text);
    if (!m || /및|또는|등 /.test(m[1])) return null;
    const limit = /^(.*\d.*?) ?(이상|초과)인 ?(?:자|가구|기업)$/.exec(m[1]);   // "소득 3천만원 이상인 자 제외" → "소득 3천만원 미만"
    if (limit) return limit[1] + (limit[2] === "이상" ? " 미만" : " 이하");
    return m[1] + ((m[1].charCodeAt(m[1].length - 1) - 0xac00) % 28 ? "이" : "가") + " 아님";
  }

  function balanced(text) {
    let depth = 0;
    for (const c of text) {
      if (c === "(") depth++;
      if (c === ")" && --depth < 0) return false;
    }
    return depth === 0;
  }

  // 혼자 읽어도 뜻이 통하면 보일 글, 아니면 null
  function readable(raw) {
    let text = strip(raw);
    if (!/^[\p{L}\p{N}(<\[【‘’'"“]/u.test(text) || EXCEPTION.test(text) || REFERS.test(raw.replace(MARKER, "")) || JARGON.test(text) || !balanced(text)) return null;
    text = text.replace(/^[<\[【(](?:공통|필수|자격|기본)[>\]】)] ?/, "");
    if (/^[<\[【(「]/.test(text) || (text.match(/\(/g) || []).length > 1) return null;   // "(기업) …"처럼 일부에게만 걸리는 말
    const label = LABEL.exec(text);
    if (label && ROLE.test(label[1].trim())) text = text.slice(label[0].length);
    else if (label && !KIND.test(label[1].trim())) return null;
    const blocked = positive(text);
    if (blocked) return blocked;
    if (/제외|불가|금지|제한|아니|없는|않/.test(text) && !/(?:않은|없는|아닌) ?(?:자|분|사람|청년|가구|기업)$/.test(text)) return null;
    text = text.replace(/ ?(?:이어야|여야|해야|하여야) ?(?:함|합니다|한다)$/, "")
      .replace(/(?:인|일) 것$/, "").replace(/(?:입니다|이다|임)$/, "").trim();
    if (text.length < 4 || text.length > LONG || /[:：]/.test(label ? text.replace(LABEL, "") : text)) return null;
    return PERSON.test(text) || STATE.test(text) ? text : null;
  }

  function skippable(raw) {
    const whole = strip(raw);
    if (EMPTY.test(whole) || HEADING.test(whole)) return true;
    if (/^[(\[]우대[)\]]/.test(whole)) return true;
    // 괄호 안의 덧붙는 말은 떼고 본다. 괄호 안에 조건이 있으면("(단, 만 60세 미만)") 빼지 않는다
    const inner = (whole.match(INNER) || []).join(" "), text = whole.replace(INNER, " ").replace(/\s+/g, " ").trim();
    if (/단[,.]|한함|한하여|불가|\d+ ?세/.test(inner) && !/대출 ?실행 ?후|납입 ?한도/.test(text)) return false;
    if (OPEN.test(text) && !MEASURE.test(whole.slice(text.length > 0 && whole.indexOf("(") > 0 ? whole.indexOf("(") : whole.length)) && !LIMITS.test(text.replace(/제한 ?없[가-힣]*/g, ""))) return true;
    if (PREFER.test(text) && !HARD.test(text) && !MEASURE.test(text) && !/우선 ?지원 ?대상 ?기업|\//.test(text) && !(LABEL.test(text) && ROLE.test(LABEL.exec(text)[1].trim()))) return true;
    // 지급 · 상환 이야기라도 신청자의 처지를 묻는 말이 있으면 남긴다. 대출이 나간 뒤의 일은 언제나 뺀다
    if (AFTER.test(text) && (/대출 ?실행 ?후|약정일|기한의 이익|대출 ?한도에서/.test(text) || !LIMITS.test(text) && !MEASURE.test(text))) return true;
    if (PAPER.test(text) && !/(?:신청|지원|참여|모집) ?(?:대상|자격)|제외|불가|인정|경우|있어야|간주|시만|가능|미만|이상|이하|(?:인|한|된|없는|있는) ?자/.test(text) && !PERSON.test(text)) return true;
    if (/^(?:사업|모집|지원|선발) ?(?:대상|인원|규모) ?[:：] ?(?:총|약)? ?[\d,]+ ?(?:명|개|팀|가구|호|건)(?:\/년| ?내외)?$/.test(text)) return true;
    return SERVICE.test(text) && text.length >= 12 && !HARD.test(text) && !MEASURE.test(text) && !/주소|졸업|경우|팀/.test(text);
  }

  // "만 19세 ~ 34세 이하인 자"처럼 나이만 적힌 문장
  const ONLY_AGE = /^(?:(?:공고일|신청일|모집공고일)? ?(?:기준|현재) ?)?만? ?\d{2}세?(?: ?이상)? ?(?:[~∼～-] ?)?(?:만 ?)?(?:\d{2}세?)? ?(?:이하|미만)?(?:에 해당하는|의|인)? ?(?:청년|자|사람)?$/;

  function sameAge(raw, ages) {
    const text = strip(raw).replace(INNER, "").replace(LABEL, "").trim();
    return ages.length > 0 && ONLY_AGE.test(text) && !/미만|초과/.test(text) && text.match(/\d{2}/g).every(function (n) { return ages.indexOf(Number(n)) >= 0; });
  }

  function subject(text) {
    return SUBJECT.findIndex(function (p) { return p.test(text); });
  }

  function squash(text) {
    return text.replace(/[^\p{L}\p{N}]/gu, "");
  }

  // 여기부터는 '하나만 맞으면' 되는 목록이거나 특정 유형의 조건이라는 말인가
  function opens(text) {
    if (HEADING.test(text)) return false;
    return EITHER.test(text) || /[:：>\]】]$/.test(text) || /^[<\[【][^>\]】]+[>\]】]$/.test(text);
  }

  function conditions(list, original, ages) {
    const out = { show: [], raws: [], hidden: 0, skipped: [], held: [] };
    const under = new Set();   // 원문에서 그런 말 뒤에 나온 문장
    let part = false;
    split(original).forEach(function (s) {
      if (part) under.add(squash(s));
      if (opens(strip(s))) part = true;
    });
    part = false;
    const found = [];
    list.forEach(function (item) {
      const s = item.text || item;
      if (item.own) { found.push([s.length <= LONG + 6 ? s : null, s, -1]); return; }
      const text = strip(s);
      if (sameAge(s, ages || [])) return;
      if (!item.keep && skippable(s)) { out.skipped.push(s); return; }
      if (opens(text)) part = true;
      const show = part || under.has(squash(s)) ? null : readable(s);
      found.push([show, s, show ? subject(show) : -1]);
    });
    found.forEach(function (f, i) {
      const twin = f[2] >= 0 && found.some(function (g, j) { return j !== i && g[2] === f[2] && g[0] !== f[0]; });
      if (f[0] && out.show.indexOf(f[0]) >= 0) return;
      if (f[0] && !twin && out.show.length < MAX) { out.show.push(f[0]); out.raws.push(f[1]); }
      else { out.hidden++; out.held.push(f[1]); }
    });
    return out;
  }

  // ---- 금액 --------------------------------------------------------------------

  const AMOUNT = /\d[\d,.]*\s?(?:천만|백만|만|억|천)?\s?원|\d[\d,.]*\s?억|\d[\d,.]*\s?%|전액|실비/;

  // 괄호 밖의 쉼표 · 빗금에서만 나눈다. 숫자 안의 쉼표(4,500)는 나누지 않는다
  function pieces(text, mark) {
    const out = [];
    let depth = 0, from = 0;
    for (let i = 0; i < text.length; i++) {
      const c = text[i];
      if ("([【{「『<".indexOf(c) >= 0) depth++;
      else if (")]】}」』>".indexOf(c) >= 0) depth--;
      else if (depth === 0 && mark.indexOf(c) >= 0 && !(/\d/.test(text[i - 1] || "") && /\d/.test(text[i + 1] || ""))) {
        out.push(text.slice(from, i));
        from = i + 1;
      }
      if (depth < 0) return [text];
    }
    if (depth !== 0) return [text];
    return out.concat(text.slice(from)).map(function (p) { return p.trim(); }).filter(Boolean);
  }

  // "60,000천원" → "6,000만원". 만원으로 떨어지지 않으면 원으로
  function won(text) {
    return text.replace(/(?<![\d,.])(\d{2,3})백만\s?원/g, function (all, n) { return (Number(n) * 100).toLocaleString("ko-KR") + "만원"; }).replace(/(\d[\d,]*)\s?천\s?원/g, function (all, digits) {
      const n = Number(digits.replace(/,/g, "")) * 1000;
      if (!Number.isSafeInteger(n) || n === 0 || /^\d$/.test(digits)) return all;   // "5천원"은 그대로 읽는다
      return n % 10000 === 0 ? (n / 10000).toLocaleString("ko-KR") + "만원" : n.toLocaleString("ko-KR") + "원";
    });
  }

  function amounts(text) {
    const parts = pieces(text, ",/;");
    // 저마다 이름이 붙어 있을 때만 나눈다. "최대 70%, 300만원 한도"의 뒤쪽은 앞의 한도이고, "월 지급한도: 가 15만원, 나 20만원"의 앞말은 모두에 걸린다
    const named = function (p) { return AMOUNT.test(p) && !/^(?:최대|최소|총|약|월|연|매월|매년|연간|월간|평균|\s)*(?:\d[\d,.]*\s?(?:천|백|만|억|%|원)|전액)/.test(p) && !/^최대 ?\d+ ?(?:회|개월|년)/.test(p); };
    const colon = parts.filter(function (p) { return /[:：]/.test(p); }).length;
    const paren = parts.filter(function (p) { return p[0] === "("; }).length;
    const each = parts.length > 1 && /당 /.test(parts[0]) && !parts.slice(1).every(function (p) { return /당 ?|\(/.test(p); });   // "1회당 가 8만원, 나 7만원"
    const list = parts.length > 1 && parts.length <= 5 && !each && parts.every(named) && (colon === 0 || colon === parts.length) && (paren === 0 || paren === parts.length) ? parts : [text];
    return list.map(function (p) {
      let t = won(p).replace(/월세금(?= ?(?:최대|월|\d))/g, "월세").replace(/\s+/g, " ");
      return t.replace(/(최대 ?\d[\d,.]*\s?[천백만억]*\s?원?) ?(?:이내|한도|까지)$/, "$1");   // '최대'와 같은 말
    });
  }

  function money(card, title) {
    const all = [title, card.summary, card.amount].filter(Boolean).join(" ");
    const aid = all.replace(/(?:낮은|저금리|저리|싼) ?(?:이자|금리)로?/g, "");
    const near = /대출|융자/.test(all);
    // 이자를 대신 내 주는 정책은 돈을 받는 것이다. 빌리는 것이 확실할 때만 '빌릴 수 있는 금액'이라고 쓴다
    const loan = near && /(?:대출|융자|자금)(?:금)?[을를]? ?(?:최대 [^ ]+ )?(?:까지 )?(?:지원|해 ?[주줘]|제공|빌려)/.test(aid) && !/이자|이차|상환액|상환 ?지원|신용 ?회복|초입금|보증료|장려금|정착지원금|수당|사업화/.test(aid);
    const period = card.period && card.period.replace(/ ?만기 ?일시 ?상환/, " 뒤 한 번에 갚기").replace(/ ?이용 ?가능(?=\)|$)/, "까지");
    return { label: loan && card.amount ? "빌릴 수 있는 금액" : null, lines: card.amount ? amounts(card.amount) : [],
      period: period ? (loan ? "대출 기간: " : near ? "지원 기간: " : "받는 기간: ") + period : null };
  }

  // ---- 서류 --------------------------------------------------------------------

  const PAPERS = /(?:서|서류|증|본|통장|사진|명세|내역|계획안?|원서|영수증|명부|이력|카드|신분증|포트폴리오|등록|동의|증빙|증명|자료|성적표|진단표|사본|초본|등본|원본|수첩)(?: ?\([^()]*\))*(?: ?각? ?\d ?(?:부|매|통|장))?(?: ?\([^()]*\))*$/;
  const ASK_MORE = /추가[^,.]{0,14}(?:징구|제출|요구|요청)|(?:징구|요구|요청)[^,.]{0,6}(?:가능|할 수|될 수)/;
  const NOT_PAPER = /공고|홈페이지|누리집|(?:필요한|제출|구비|신청|공통|개별|추가) ?서류$|택 ?\d|중 ?\d|해당 ?(?:시|자)$/;
  const NO_PAPERS = /^(?:해당 ?(?:사항)? ?없음|없음|불필요|[-.x]+)$/i;

  function documents(text) {
    const whole = (text || "").replace(/\\+r?/g, " ").trim();
    if (!whole || NO_PAPERS.test(strip(whole) || "-")) return { items: [], more: null, elsewhere: false };
    const rows = whole.replace(/,\s*\n\s*/g, ", ").split("\n").map(function (r) { return r.split(/^\s*1[.)]/.test(r) ? /\s+(?=\d{1,2}[.)]\s?[가-힣])/ : /\s*(?=[①-⑳])/); }).flat().map(function (r) { return r.trim(); }).filter(Boolean);
    if (whole.length <= 70 && !PAPERS.test(strip(whole)) && /공고|붙임|첨부|홈페이지|누리집|요강|문의|상이|연락/.test(whole) && pieces(whole, ",").length === 1) return { items: [], more: null, elsewhere: true };
    let more = null;
    const main = rows.filter(function (r) {
      const extra = ASK_MORE.test(r) && r.length <= 50;
      if (extra) more = "ask";
      return !extra;
    });
    const marked = main.length > 1 && main.every(function (r) { return MARKER.test(r); });
    if (main.length === 0 || (main.length > 1 && !marked && main.some(function (r) { return MARKER.test(r); }))) return null;
    // 큰 항목 아래에 딸린 줄(※ · ☞ · 다른 글머리표)이 있으면 어느 서류의 말인지 섞인다 → 원문 그대로
    const kinds = new Set(main.map(function (r) { const m = /^(?:[①-⑳]|\(?\d{1,2}[.)]|[가-하][.)]|\S)/.exec(r)[0]; return /\d/.test(m) ? "1" : /[①-⑳]/.test(m) ? "①" : /^[가-하]/.test(m) ? "가" : m; }));
    if (marked && (kinds.size > 1 || kinds.has("※") || kinds.has("☞"))) return null;
    const items = [];
    for (const r of main) {
      let line = strip(r);
      if (/ ?등(?: ?(?:제출|서류))?$/.test(line)) { more = more || "etc"; line = line.replace(/ ?등(?: ?(?:제출|서류))?$/, ""); }
      const parts = pieces(line, ",");
      const tagged = parts.filter(function (p) { return /^\((?:필수|선택)/.test(p); }).length;
      if (tagged > 0 && tagged < parts.length) return null;
      const list = parts.length > 1 && !/각 ?\d ?부/.test(line) ? parts : [line];
      for (const p of list) {
        if (/^(?:그 ?외|기타)/.test(p) && list.length + main.length > 2) { more = more || "etc"; continue; }
        if (/\s\d{1,2}[.)] |^\[|\[선택/.test(p)) return null;   // 번호나 필수 · 선택이 목록 중간에 섞인 글
        if (NOT_PAPER.test(p.replace(INNER, "").trim()) || p.length < 2 || p.length > 45 || !PAPERS.test(p) || /[:：]|^(?:및|또는) /.test(p) || !balanced(p)) return null;
        if (items.indexOf(p) < 0) items.push(p);
      }
    }
    if (items.length === 0) return null;
    return { items: items, more: more, elsewhere: false };
  }

  function papersIn(text) {
    return /(?:제출|구비|신청|필요|첨부) ?서류\s*(?:\([^)]*\))?\s*[:：]|^[^가-힣]*(?:제출|구비) ?서류[^가-힣]*$/m.test(text || "");
  }

  // 서류 사전에서 이름이 똑같은 것. 띄어쓰기 · 부수 · 괄호 속 설명은 보지 않는다. 비슷한 이름은 다른 서류일 수 있어 잇지 않는다
  function sameDocument(name, dictionary) {
    const bare = function (t) { return t.replace(/ ?각? ?\d ?(?:부|매|통|장)$/, "").replace(/\s+/g, ""); };
    const full = bare(name), short = bare(name.replace(INNER, "").trim());
    const find = function (want) { return dictionary.find(function (d) { return bare(d.name) === want; }); };
    return find(full) || find(short) || null;
  }

  // ---- 방문 · 우편 신청 -----------------------------------------------------------

  const ONLINE = /온라인|인터넷|홈페이지|누리집|이메일|e-?mail|전자우편|구글 ?폼|네이버 ?폼|포털|복지로|정부24|고용24|워크넷|잡아바|앱(?![가-힣])|앱을|전자 ?접수|시스템|어플|톡 |링크|QR|비대면|@|https?:|www\.|\.(?:kr|com|net|me|gle)/i;

  function offline(method, modes) {
    const rows = (method || "").split("\n").filter(function (r) { return !/(?:방문|우편)[^\n]{0,25}(?:접수|신청|제출|지원)?\s?(?:은|는)?\s?(?:불가|불인정|받지 않)/.test(r) || /(?:방문|우편)[^\n]{0,6}만 /.test(r); });
    const visit = rows.some(function (r) { return /(?:방\s*문|내방|창구)(?!\s?(?:상담|교육|서비스|객|판매|점검|조사|건강|간호|돌봄|진료|이용|대여|반납|수령|교환|일정|예약|컨설팅|면접))/.test(r); });
    const mail = rows.some(function (r) { return /(?<!전자 ?)우편(?!번호|물)/.test(r); });
    const known = modes && modes.length > 0;
    const label = [visit && "방문", mail && "우편"].filter(Boolean).join(" · ") || null;
    return { label: label, only: !!label && (known ? modes.indexOf("OFFLINE") >= 0 && modes.indexOf("ONLINE") < 0 : true) && !ONLINE.test(method) };
  }

  global.ChajagaPlain = { conditions: conditions, skippable: skippable, split: split, amounts: amounts, money: money, documents: documents, papersIn: papersIn, sameDocument: sameDocument, offline: offline };
})(typeof window === "undefined" ? globalThis : window);
