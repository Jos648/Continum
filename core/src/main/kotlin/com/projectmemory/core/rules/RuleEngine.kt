package com.projectmemory.core.rules

import com.projectmemory.core.model.Kind
import com.projectmemory.core.text.Text

object Rules {
    private const val MAX_CLAUSE_FOR_REGEX = 1200

    // "*" matches any letter suffix.
    private fun rule(words: String): Regex {
        val body = Text.fold(words).replace("*", "\\p{L}*")
        return Regex("(?<!\\p{L})(?:$body)(?!\\p{L})")
    }

    private val trailingQuestion = Regex("\\?+[\"'”’)\\]]*\\s*$")

    // Conditional extraction patterns (Weakness #3: keep actionable consequents, drop hypothetical antecedents).
    private val leadingCond = Regex(
        "^(?:eger|eğer|if|если|when|когда)\\b[^,;]{2,140}(?:[,;]|\\b(?:then|o zaman|onda|то)\\b)\\s*(.+)$"
    )
    private val trailingCond = Regex(
        "^(.{4,}?)\\s+(?:eger|eğer|if|если)\\b.*$"
    )
    private val trBareCond = Regex(
        "^\\s*(?:[\\p{L}\\p{N}_-]+\\s+){0,5}[\\p{L}]{2,}(?:irsa|irse|arsa|erse|ursa|urse|yorsa|yorse|bozuksa|yoksa|varsa|olursa|kopsa|giderse|kalirsa)[, ]+(.+)$"
    )
    private val bareCondStart = Regex("^(?:eger|eğer|if|если)\\b")
    private val hypotheticalQuestion = Regex(
        "\\b(?:would|might|could|what happens|ne olur|nə olardı|ne olardi|что произойдет|что будет)\\b"
    )
    private val speculativeOnly = Regex(
        "^(?:baxariq|baxarıq|bakarız|bakariz|посмотрим|we might|we'll see)\\b"
    )

    // Weakness #4: feature requests / UI / logging tasks that mention "error" or "bug" are NOT bugs.
    private val errorFeatureContext = rule(
        "error handl*|error messag*|error dialog*|error screen*|error page*|error boundar*|error log*|" +
            "error report*|error code*|error toast*|error banner*|error notif*|error state*|error validat*|" +
            "bug report*|crash report*|crash log*|" +
            "xəta mesaj*|xeta mesaj*|xəta emal*|xeta emal*|xəta ekran*|xeta ekran*|xəta səhif*|xeta sehif*|" +
            "xəta loq*|xeta loq*|xəta idar*|xeta idar*|bug hesabat*|xəta bildiri*|xeta bildiri*|" +
            "hata mesaj*|hata yönet*|hata yonet*|hata ekran*|hata bildirim*|hata ayıkla*|hata ayikla*|" +
            "bug rapor*|çökme günlüğ*|cokme gunlug*|" +
            "обработк* ошиб*|сообщени* об ошиб*|экран* ошиб*|логировани* ошиб*|отч[её]т* о баг*|уведомлени* об ошиб*"
    )

    private val request = rule(
        "bilərsən*|bilərsiniz*|bilersen*|bilersiniz*|can you|could you|would you|please add|please fix|" +
            "misin|mısın|musun|müsün|можешь|можете|zəhmət olmasa|zehmet olmasa"
    )
    private val cancel = rule(
        "ləğv edildi|ləğv etdik|ləğv olundu|legv edildi|legv etdik|legv olundu|" +
            "lazım deyil|lazim deyil|ehtiyac yoxdur|imtina etdik|" +
            "iptal edildi|iptal|vazgeçtik|vazgectik|gerek yok|gerekli değil|gerekli degil|" +
            "cancelled|canceled|no longer needed|won't do|wont do|drop the|" +
            "отменено|отменили|больше не нужен|не нужно делать|не надо"
    )
    private val reopen = rule(
        "yenə işləmir|yene islemir|hələ də işləmir|hele de islemir|yenidən xarab|yeniden xarab|" +
            "hâlâ çalışmıyor|hala calismiyor|yine çalışmıyor|yine calismiyor|" +
            "still not working|still broken|broken again|regression|" +
            "снова не работает|всё ещё не работает|все еще не работает"
    )
    private val notDone = rule(
        "hazır deyil|hazir deyil|edilməyib|edilmeyib|edilmədi|edilmedi|olunmayıb|olunmayib|" +
            "tamamlanmayıb|tamamlanmayib|bitməyib|bitmeyib|düzəlməyib|duzelmeyib|yazılmayıb|yazilmayib|" +
            "*madım|*mədim|*madim|*medim|*mayıb|*məyib|*mayib|*meyib|*madıq|*mədik|*madiq|*medik|" +
            "*mamış*|*məmiş*|*mamis*|*memis*|bilmirəm|bilmirem|" +
            "hazır değil|hazir degil|yapılmadı|yapilmadi|tamamlanmadı|tamamlanmadi|" +
            "eklenmedi|düzeltilmedi|duzeltilmedi|çözülmedi|cozulmedi|bitmedi|bitirmedik|düzeltmedik|eklemedim|" +
            "not done|not ready|not yet|not fixed|not completed|not implemented|not tested|" +
            "isn't done|isn't ready|hasn't been|haven't|haven't finished|haven't tested|" +
            "не готово|не сделано|не исправлено|не исправлен|не выполнено|не добавлено|не добавлена|" +
            "не реализован*|не написан*|не завершено|не завершена|не добавил|не исправил|пока не|ещё не|еще не"
    )
    private val decisionNeg = rule(
        "qərar vermədik|qerar vermedik|qərara almadıq|qerara almadiq|" +
            "karar vermedik|anlaşmadık|anlasmadik|" +
            "didn't decide|haven't decided|not decided|no decision yet|" +
            "не решили|пока не договорились"
    )
    private val clean = rule(
        "xəta yoxdur|xeta yoxdur|səhv yoxdur|sehv yoxdur|problem yoxdur|xəta vermir|xeta vermir|risk yoxdur|" +
            "hata yok|sorun yok|risk yok|" +
            "no errors|no error|no problem|no risk|no issues|" +
            "нет ошибок|ошибок нет|нет риска|проблем нет"
    )
    private val inProgress = rule(
        "üzərində işləyir*|uzerinde isleyir*|davam edir|" +
            "üzerinde çalış*|uzerinde calis*|devam ediyor|" +
            "currently working on|working on|in progress|wip|" +
            "сейчас работаю|в процессе"
    )
    private val blocked = rule(
        "bloklanıb|bloklanib|gözləmədədir|gozlemededir|" +
            "engellendi|beklemede|takıldı|takildi|" +
            "blocked by|blocked|waiting on|" +
            "заблокирован*|ждёт результат*|ждет результат*|ждёт|ждет"
    )
    private val decision = rule(
        "qərar verdik|qerar verdik|qərara aldıq|qerara aldiq|qərarlaşdırdıq|qerarlasdirdiq|" +
            "razılaşdıq|razilasdiq|seçdik|secdik|son seçim*|istifadə edəcəyik|istifade edeceyik|" +
            "işlədəcəyik|isledeceyik|keçdik|kecdik|əvəz etdik|evez etdik|imtina etdik|" +
            "əvəzinə|evezine|bundan sonra|" +
            "karar verdik|kararlaştırdık|kararlastirdik|kullanacağız|kullanacagiz|seçtik|sectik|" +
            "geçtik|gectik|değiştirdik|degistirdik|son karar*|vazgeçip|vazgecip|artık değil|artik degil|" +
            "bıraktık|biraktik|yerine|" +
            "we decided|decided to|decision:|we will use|we'll use|let's use|let's go with|going with|" +
            "switched from|switched to|migrated from|moved from|replaced|in favor of|rather than|instead of|" +
            "stick with|we chose|we picked|agreed on|no longer using|" +
            "мы решили|решил|принято решение|будем использовать|давай использовать|" +
            "перешли с|переходим с|заменили|заменим|отказались от|в пользу|договорились|выбрали|" +
            "больше не используем|оставляем|вместо|выбор пал"
    )
    private val future = rule(
        "ediləcək|edilecek|olunacaq|hazırlanacaq|hazirlanacaq|edəcəyik|edeceyik|hazırlayacağıq|hazirlayacagiq|" +
            "tamamlandıqdan sonra|" +
            "yapılacak|yapilacak|yapacağız|yapacagiz|eklenecek|" +
            "will be|going to|will implement|next sprint|" +
            "будет сделано|сделаем|на следующей неделе|доделать позже"
    )
    private val done = rule(
        "tamamlandı|tamamlandi|tamamlanıb|tamamlanib|tamamladım|tamamladim|tamamladıq|tamamladiq|" +
            "hazırdır|hazirdir|düzəldildi|duzeldildi|düzəltdim|duzeltdim|düzəldi|duzeldi|edildi|olundu|" +
            "əlavə etdim|elave etdim|həll edildi|hell edildi|həll olundu|hell olundu|" +
            "bitdi|bitti|bitirdik|işlədi|isledi|artıq işləyir|artiq isleyir|düzgün işləyir|duzgun isleyir|" +
            "problemsiz işləyir|problemsiz isleyir|artık hazır|artik hazir|" +
            "çözüldü|cozuldu|eklendi|ekledim|düzeltildi|duzeltildi|düzelttik|duzelttik|tamamladık|tamamladik|" +
            "yapıldı|yapildi|güncellendi|guncellendi|temizlendi|artık çalışıyor|artik calisiyor|hazır|başarıyla geçti|" +
            "done|fixed|completed|implemented|added|resolved|finished|deployed|merged|verified|closed|works now|now works|" +
            "tests passed|testlər keçdi|testler kecdi|" +
            "готово|готов|сделано|исправлено|исправил|исправили|починил|починили|добавлено|добавил|добавили|" +
            "выполнено|завершена|закончил|закрыт|проверен|теперь работает|уже работает|уже готов"
    )
    private val imperative = rule(
        "əlavə et|əlavə elə|elave et|elave ed|elave edek|düzəlt|duzelt|hazırla|hazirla|yenilə|yenile|" +
            "çıxar|cixar|sil|yaz|göstər|goster|yoxla|yarat|uzat|" +
            "ekle|düzelt|duzelt|güncelle|guncelle|kaldır|kaldir|kontrol et|düzenle|göster|goster|büyüt|yap|" +
            "add|fix|implement|remove|update|create|build|show|display|retry|check|verify|validate|clean up|" +
            "document|remember to|make sure|stream|" +
            "добавь|исправь|создай|обнови|удали|проверь|повтори|читай|защити"
    )
    private val error = rule(
        "xəta*|xeta*|səhv*|sehv*|işləmir|islemir|açılmır|acilmir|alınmır|alinmir|çökür|cokur|bağlanır|baglanir|" +
            "hata*|çalışmıyor|calismiyor|açılmıyor|acilmıyor|çöküyor|cokuyor|kapanıyor|kapaniyor|bozuldu|sorun var|" +
            "error|errors|bug|crash*|crashes|throws|exception|failed|fails|not working|doesn't work|does not work|" +
            "can't|cannot|broken|" +
            "ошибк*|не работает|не открывается|падает|упало|вылетает|сбой|баг|проблема с|исключение*"
    )
    private val risk = rule("risk*|təhlükə*|tehluke*|tehlike*|опасн*|риск*")
    private val goal = rule("məqsəd*|meqsed*|hədəf*|hedef*|amac*|amaç*|goal|objective|aim|цель")
    private val task = rule(
        "lazım*|lazim*|gərək*|gerek*|*malıdır|*məlidir|*malidir|*melidir|*malıyıq|*məliyik|" +
            "dəyiş|deyis|yarat|yoxla|istəyirəm|isteyirem|istəyirik|isteyirik|" +
            "gerekiyor|yapılmalı|yapilmali|eklenmeli|hazırlanmalı|hazirlanmali|iyileştirmeliyiz|istiyorum|" +
            "todo|need to|needs to|have to|should|must|next step|" +
            "нужно|надо|стоит добавить|следующий шаг|обязательно"
    )
    private val doubt = rule("bəlkə|belke|deyəsən|deyesen|ola bilər|ola biler|belki|galiba|maybe|might|perhaps|возможно|может быть")

    private fun safeFold(clause: String): String =
        Text.fold(if (clause.length > MAX_CLAUSE_FOR_REGEX) clause.substring(0, MAX_CLAUSE_FOR_REGEX) else clause)

    /**
     * Strips conditional antecedents while keeping actionable consequents intact.
     * Never alters the caller's original text — used only internally for rule classification.
     */
    private fun extractEffectiveClause(folded: String): String? {
        if (hypotheticalQuestion.containsMatchIn(folded)) return null

        leadingCond.find(folded)?.let { m ->
            val consequent = m.groupValues[1].trim()
            if (consequent.length < 3 || speculativeOnly.containsMatchIn(consequent)) return null
            return consequent
        }
        trailingCond.find(folded)?.let { m ->
            val main = m.groupValues[1].trim().trimEnd(',', ';')
            if (main.length >= 3 && !speculativeOnly.containsMatchIn(main)) return main
        }
        // Pure conditional without comma/consequent
        if (bareCondStart.containsMatchIn(folded)) return null

        trBareCond.find(folded)?.let { m ->
            val consequent = m.groupValues[1].trim()
            if (consequent.length >= 3 && !speculativeOnly.containsMatchIn(consequent)) {
                return consequent
            }
        }
        return folded
    }

    fun uncertain(clause: String): Boolean = doubt.containsMatchIn(safeFold(clause))

    fun classify(clause: String): Kind? {
        val rawFolded = safeFold(clause)
        if (trailingQuestion.containsMatchIn(clause)) {
            return if (request.containsMatchIn(rawFolded)) Kind.REQUEST else null
        }

        val t = extractEffectiveClause(rawFolded) ?: return null
        fun has(r: Regex) = r.containsMatchIn(t)

        val isErrorFeature = has(errorFeatureContext)

        return when {
            has(cancel) -> Kind.CANCEL
            has(reopen) -> Kind.REOPEN
            has(decisionNeg) -> null
            has(notDone) -> Kind.NOT_DONE
            has(clean) -> Kind.CLEAN
            has(blocked) -> Kind.BLOCKED
            has(inProgress) -> Kind.IN_PROGRESS
            has(decision) -> Kind.DECISION
            has(goal) -> Kind.GOAL
            has(future) -> Kind.FUTURE
            has(done) -> Kind.DONE
            // Check request/imperative/task BEFORE error when framed as an error-handling feature or action.
            isErrorFeature && (has(request) || has(imperative) || has(task)) -> Kind.TASK
            has(imperative) -> Kind.IMPERATIVE
            has(request) -> Kind.REQUEST
            isErrorFeature -> Kind.TASK
            has(risk) -> Kind.RISK
            has(error) -> Kind.ERROR
            has(task) -> Kind.TASK
            else -> null
        }
    }
}
