package com.pixel.player.data.playlist.nlp

import com.pixel.player.data.playlist.nlp.MoodProfile.CHILL
import com.pixel.player.data.playlist.nlp.MoodProfile.DISCOVERY
import com.pixel.player.data.playlist.nlp.MoodProfile.FAVORITES
import com.pixel.player.data.playlist.nlp.MoodProfile.HAPPY
import com.pixel.player.data.playlist.nlp.MoodProfile.MOST_PLAYED
import com.pixel.player.data.playlist.nlp.MoodProfile.RECENT
import com.pixel.player.data.playlist.nlp.MoodProfile.RECENTLY_PLAYED
import com.pixel.player.data.playlist.nlp.MoodProfile.SAD
import com.pixel.player.data.playlist.nlp.MoodProfile.UNPLAYED
import com.pixel.player.data.playlist.nlp.MoodProfile.WORKOUT

/**
 * How one language words a mix request. Data only: [NlpLexicon] compiles these tables and
 * [RequestReader] applies them.
 *
 * Fields hold comma-separated words and phrases in their normal spelling; accents and case do not
 * matter. A word ending in `*` accepts any ending. All languages are read at once, since people
 * type requests in other languages than the app's, so a word that means something else in another
 * language must be left out or given as part of a phrase (German "die", Norwegian "to").
 *
 * The composer's own suggestions (`mix_moment_…` and `mix_decades` in every language) have to be
 * covered here; SmartMixRequestTest checks them.
 */
internal class RequestVocabulary(
    /** Beyond the English and Spanish words of [MoodProfile]. */
    val moods: Map<MoodProfile, String> = emptyMap(),
    /** "without": what follows is left out of the mix. */
    val exclude: String = "",
    /** "not too": only the next description is left out. */
    val excludeOne: String = "",
    /** "hariç": what comes before it is left out. */
    val excludeBefore: String = "",
    /** "only": a strict request. */
    val only: String = "",
    /** "similar to" an artist, song or album that follows. */
    val like: String = "",
    /** "gibi": similar to what comes before it. */
    val likeBefore: String = "",
    val and: String = "",
    /** Words that start a new thought and so end what "without" covers. */
    val turn: String = "",
    /** Words that say nothing about which songs to pick. */
    val filler: String = "",
    /** Spelled-out decades from the 1950s on, in order; `/` separates alternatives. */
    val decades: String = "",
    /** Words before a number that make it a decade: "años 90". */
    val decadeOpening: String = "",
    /** Endings that make a number a decade, written onto it or after it: "90s", "90'lar", "90年代". */
    val decadeEnding: String = "",
    val yearBefore: String = "",
    val yearAfter: String = "",
    val yearSince: String = "",
    val yearUntil: String = "",
    /** The same four, where the language puts them after the year. */
    val beforeYearEnding: String = "",
    val afterYearEnding: String = "",
    val sinceYearEnding: String = "",
    val untilYearEnding: String = "",
    /** Between two years: "1990 to 2000". */
    val yearTo: String = "",
    /** Before two years joined by "and". */
    val yearBetween: String = "",
    /** Counted songs: "30 songs". */
    val songs: String = "",
    val hours: String = "",
    val minutes: String = "",
    /** `number=word`, with `/` between alternatives. */
    val numbers: String = "",
    /** `minutes=phrase` for lengths of time that are not a number and a unit. */
    val durations: String = "",
)

internal val REQUEST_VOCABULARIES: Map<String, RequestVocabulary> = mapOf(
    "en" to RequestVocabulary(
        exclude = "no, not, without, except, except for, excluding, avoid, skip, never, nothing, minus, " +
            "anything but, everything but, everyone but, all but, other than, apart from, aside from, " +
            "instead of, rather than, leave out, isn't, isnt, aren't, arent, do not, does not, do not like, " +
            // Unlike "never played" and "never listened to", which ask for unplayed songs.
            "never play, never listen, not play, not listen, don't listen, dont listen, don't play, dont play, " +
            "don't want, dont want, don't include, dont include, don't add, dont add, don't give, dont give, " +
            "don't like, dont like, don't put, dont put, doesn't include, doesnt include, doesn't have, doesnt have",
        excludeOne = "not too, not so, not very, not that, not overly, nothing too",
        only = "only, exclusively, nothing but, nobody but, none but",
        like = "like, similar to, sounds like, sound like, sounding like, kind of like, in the style of, along the lines of",
        and = "and, or, nor",
        turn = "but, for, with, from, by, just, play, playing, more, want, give, then",
        filler = "the, a, an, if, else, when, at, about, against, into, through, during, above, below, before, after, " +
            "between, to, of, in, on, some, any, that, this, my, me, i, you, it, is, are, we, us, our, your, who, what, " +
            "which, where, have, has, be, ve, ll, re, wanna, gonna, please, pls, music, song, songs, playlist, playlists, " +
            "list, track, tracks, tune, tunes, hit, hits, mix, mixtape, vibe, vibes, mood, library, band, artist, artists, " +
            "all, every, everything, everyone, anything, something, someone, most, other, others, misc, lot, lots, kind, " +
            "stuff, thing, things, early, show, make, generate, create, add, put, hear, listen, listening, let, get, " +
            "released, year, years, decade, era, not only, non stop, would like, d like, id like, feel like, feels like",
        decades = "fifties, sixties, seventies, eighties, nineties, noughties/two thousands",
        decadeEnding = "s, ies",
        yearBefore = "before, before the year, pre, prior to, earlier than, older than",
        yearAfter = "after, post, later than, newer than",
        yearSince = "since, starting from, starting in",
        yearUntil = "until, till, up to",
        sinceYearEnding = "onwards, onward, and later, and newer, or later, or newer, and up",
        untilYearEnding = "and earlier, and older, or earlier, or older",
        yearTo = "to, till, until, through, thru",
        yearBetween = "between",
        songs = "song, songs, track, tracks, tunes, hits",
        hours = "hour, hours, hr, hrs, h",
        minutes = "minute, minutes, min, mins",
        numbers = "1=one/an/a, 2=two/a couple of/couple of, 3=three, 4=four, 5=five, 6=six, 7=seven, 8=eight, 9=nine, " +
            "10=ten, 12=twelve/dozen/a dozen, 15=fifteen, 20=twenty, 25=twenty five, 30=thirty, 40=forty, 50=fifty, 100=hundred/a hundred",
        durations = "30=half an hour/half hour, 90=an hour and a half/one and a half hours",
    ),
    "es" to RequestVocabulary(
        exclude = "no, sin, menos, excepto, salvo, nada, nunca, todo menos, cualquier cosa menos, aparte de, en vez de, " +
            "que no sea, que no sean, no quiero, no pongas, no incluyas, no me gusta, no me gustan",
        excludeOne = "no muy, no tan, no demasiado, nada muy",
        only = "solo, solamente, exclusivamente, únicamente, nada más que",
        like = "como, parecido a, parecida a, parecidos a, parecidas a, similar a, similares a, al estilo de, " +
            "del estilo de, estilo, tipo",
        and = "y, e, o, u, ni",
        turn = "pero, para, con, de, por, más, quiero, pon, ponme, reproduce",
        filler = "la, el, los, las, lo, un, una, unos, unas, en, que, mi, mis, me, te, es, son, algo, del, al, canción, " +
            "canciones, música, reproducir, lista, listas, tema, temas, escuchar, oír, poner, dame, hazme, crear, crea, " +
            "genera, todo, toda, todos, todas, cualquier, cosa, cosas, favor, éxito, éxitos, biblioteca, grupo, artista, " +
            "artistas, año, años, década, antes, después, entre, desde, hasta",
        decades = "cincuenta/cincuentas, sesenta/sesentas, setenta/setentas, ochenta/ochentas, noventa/noventas",
        decadeOpening = "de los, en los, años, los años, de los años, década de, década de los, década del",
        yearBefore = "antes de, antes del, anterior a, anteriores a",
        yearAfter = "después de, después del, posterior a, posteriores a",
        yearSince = "desde, a partir de",
        yearUntil = "hasta",
        yearTo = "a, al, hasta",
        yearBetween = "entre",
        songs = "canción, canciones, tema, temas, pistas, éxitos",
        hours = "hora, horas",
        minutes = "minuto, minutos",
        numbers = "1=una/un, 2=dos, 3=tres, 4=cuatro, 5=cinco, 6=seis, 10=diez, 15=quince, 20=veinte, 25=veinticinco, 30=treinta, 100=cien",
        durations = "30=media hora, 90=una hora y media",
    ),
    "de" to RequestVocabulary(
        moods = mapOf(
            CHILL to "entspann*, ruhig*, chillig*, gemütlich*, sanft*, gelassen*, schlafen, einschlafen, lernen, lesen, " +
                "abschalten, konzentration, konzentrieren, meditieren",
            WORKOUT to "training, trainieren, krafttraining, sport, laufen, joggen, fitness, schwungvoll*, energiegeladen*, " +
                "energisch*, kraftvoll*, motivierend*",
            SAD to "traurig*, melanchol*, liebeskummer, herzschmerz, einsam*, regnerisch*, zum weinen",
            HAPPY to "gute laune, guter laune, gut gelaunt, fröhlich*, glücklich*, feiern, tanzen, sommer, sonnig*, lustig*, schwungvoll*",
            FAVORITES to "lieblings*, favorit*, die ich mag, ich mag",
            MOST_PLAYED to "meistgespielt*, meistgehört*, am meisten gespielt*, am meisten gehört*, am häufigsten gespielt*, am häufigsten gehört*",
            RECENT to "zuletzt hinzugefügt*, kürzlich hinzugefügt*, neu hinzugefügt*, neueste*, neuste*",
            RECENTLY_PLAYED to "zuletzt gespielt*, zuletzt gehört*, kürzlich gespielt*, kürzlich gehört*",
            UNPLAYED to "nie gespielt*, nie gehört*, noch nie gespielt*, noch nie gehört*, noch nicht gehört*, ungespielt*, ungehört*",
            DISCOVERY to "entdecken, zufällig*, überrasch*, neue, neues",
        ),
        exclude = "ohne, außer, kein, keine, keinen, keinem, keiner, nicht, niemals, abgesehen von, bis auf, anstatt, statt",
        excludeOne = "nicht zu, nicht so, nicht allzu, nichts zu",
        only = "nur, ausschließlich, nichts als, nichts außer",
        like = "wie, so wie, ähnlich wie, klingt wie, klingen wie, im stil von",
        and = "und, oder, noch, sowie",
        turn = "aber, für, mit, von, vom, aus, sondern, lieber, spiel, spiele, mehr, möchte, ich will",
        filler = "der, die, das, den, dem, des, ein, eine, einen, einer, eines, ist, sind, im, zum, zur, ich, mir, mich, " +
            "musik, lied, lieder, liedern, stück, stücke, titel, alle, alles, jede, jeden, etwas, bitte, spielen, abspielen, " +
            "hören, gib, mach, mache, mischung, jahr, jahre, jahren, jahrzehnt, bibliothek, künstler, gruppe",
        decades = "fünfziger*, sechziger*, siebziger*, achtziger*, neunziger*",
        decadeEnding = "er, ern, ers",
        yearBefore = "vor, älter als",
        yearAfter = "nach, neuer als",
        yearSince = "seit, ab",
        yearUntil = "bis",
        yearTo = "bis",
        yearBetween = "zwischen",
        songs = "lied, lieder, liedern, songs, stück, stücke, titel",
        hours = "stunde, stunden, std",
        minutes = "minute, minuten, min",
        numbers = "1=eine/ein/einer, 2=zwei, 3=drei, 4=vier, 5=fünf, 6=sechs, 10=zehn, 15=fünfzehn, 20=zwanzig, 25=fünfundzwanzig, " +
            "30=dreißig, 50=fünfzig, 100=hundert",
        durations = "30=halbe stunde/halben stunde, 90=anderthalb stunden/eineinhalb stunden",
    ),
    "fr" to RequestVocabulary(
        moods = mapOf(
            CHILL to "détente, détendre, relaxant*, relaxation, calmes, doux, douce, douces, douceur, apaisant*, tranquille*, " +
                "étudier, réviser, révisions, sommeil, lire, concentration",
            WORKOUT to "sport, entraînement, entraîner, courir, course à pied, musculation, muscu, énergique*, dynamique*, motivant*",
            SAD to "tristesse, pleurer, mélancoli*, nostalgi*, pluie, rupture, cœur brisé",
            HAPPY to "fête, fêtes, bonne humeur, joyeux, joyeuse*, heureux, heureuse*, danser, soleil, festif*, festive*, entraînant*",
            FAVORITES to "favoris, préféré*, j'aime, que j'aime",
            MOST_PLAYED to "plus écouté*, plus joué*",
            RECENT to "ajouté* récemment, récemment ajouté*, derniers ajouts, nouveautés",
            RECENTLY_PLAYED to "écouté* récemment, récemment écouté*, joué* récemment, récemment joué*",
            UNPLAYED to "jamais écouté*, jamais entendu*, jamais joué*, pas encore écouté*",
            DISCOVERY to "découvrir, découverte*, au hasard, aléatoire*, surprends moi",
        ),
        exclude = "sans, sauf, excepté, hormis, hors, pas, pas de, pas d', mais pas, jamais, rien de, tout sauf, à part, " +
            "au lieu de, je n'aime pas, n'aime pas, je ne veux pas, ne veux pas",
        excludeOne = "pas trop, pas très, pas si",
        only = "seulement, uniquement, exclusivement, rien que",
        like = "comme, similaire à, similaires à, semblable à, dans le style de, style",
        and = "et, ou, ni",
        turn = "mais, pour, avec, de, du, des, d', par, plutôt, joue, mets, plus, veux, juste",
        filler = "le, les, la, l', une, un, au, aux, ma, mes, moi, je, tu, ce, cette, ces, est, qui, que, quelque, quelques, " +
            "chose, musique, musiques, chanson, chansons, morceau, morceaux, titre, titres, tous, tout, toute, toutes, écouter, " +
            "jouer, mettre, s'il te plaît, s'il vous plaît, svp, stp, liste, année, années, décennie, groupe, artiste, artistes, bibliothèque",
        decadeOpening = "années, les années, des années",
        decades = "années cinquante, années soixante, années soixante dix, années quatre vingt/années quatre vingts, années quatre vingt dix",
        yearBefore = "avant, d'avant",
        yearAfter = "après, d'après",
        yearSince = "depuis, à partir de",
        yearUntil = "jusqu'en, jusqu'à, jusqu'aux",
        yearTo = "à, au, aux, jusqu'en, jusqu'à",
        yearBetween = "entre",
        songs = "chanson, chansons, morceau, morceaux, titre, titres",
        hours = "heure, heures, h",
        minutes = "minute, minutes, min",
        numbers = "1=une/un, 2=deux, 3=trois, 4=quatre, 5=cinq, 6=six, 10=dix, 15=quinze, 20=vingt, 25=vingt cinq, 30=trente, 50=cinquante, 100=cent",
        durations = "30=demi heure/une demi heure, 90=une heure et demie",
    ),
    "it" to RequestVocabulary(
        moods = mapOf(
            CHILL to "rilass*, tranquill*, studiare, dormire, sonno, leggere, concentrazione",
            WORKOUT to "allenament*, allenarsi, allenarmi, palestra, correre, corsa, energic*, sport",
            SAD to "tristi, tristezza, malinconi*, piangere, pioggia, nostalgi*, cuore spezzato",
            HAPPY to "festa, feste, buon umore, buonumore, allegr*, felice, felici, felicità, ballare, divertent*",
            FAVORITES to "preferit*, mi piace, mi piacciono, che mi piacciono",
            MOST_PLAYED to "più ascoltat*, più riprodott*, più suonat*",
            RECENT to "aggiunt* di recente, aggiunt* recentemente, ultimi aggiunti, ultime aggiunte, novità",
            RECENTLY_PLAYED to "ascoltat* di recente, ascoltat* recentemente, riprodott* di recente, riprodott* recentemente",
            UNPLAYED to "mai ascoltat*, mai sentit*, mai riprodott*, non ascoltat*",
            DISCOVERY to "scoprire, scopri, casuale, casuali, a caso, sorprendimi",
        ),
        exclude = "senza, tranne, eccetto, escluso, esclusa, esclusi, escluse, niente, a parte, tutto tranne, al posto di, " +
            "invece di, non voglio, non mettere, non mi piace, non mi piacciono, ma non",
        excludeOne = "non troppo, non molto, non così",
        only = "soltanto, solamente, unicamente, nient'altro che",
        like = "come, simile a, simili a, nello stile di, in stile, stile",
        and = "e, ed, o, oppure, né",
        turn = "ma, per, con, di, da, dei, della, degli, delle, dai, più, voglio, metti, suona",
        filler = "il, lo, la, i, gli, le, un, uno, una, mi, miei, mie, musica, canzone, canzoni, brano, brani, traccia, tracce, " +
            "tutto, tutta, tutti, tutte, qualcosa, qualche, per favore, per piacere, ascoltare, riproduci, fammi, sentire, anno, " +
            "anni, decennio, gruppo, libreria, raccolta, che, sono, nel, nella, alla",
        decades = "cinquanta, sessanta, settanta, ottanta, novanta",
        decadeOpening = "anni, gli anni, degli anni, negli anni",
        yearBefore = "prima del, prima degli anni, precedenti al",
        yearAfter = "dopo il, dopo, successivi al",
        yearSince = "dal, a partire dal",
        yearUntil = "fino al",
        yearTo = "al, a, fino al",
        yearBetween = "tra, fra, tra il, fra il",
        songs = "canzone, canzoni, brano, brani, tracce",
        hours = "ora, ore",
        minutes = "minuto, minuti",
        numbers = "1=una/un/un', 2=due, 3=tre, 4=quattro, 5=cinque, 6=sei, 10=dieci, 15=quindici, 20=venti, 25=venticinque, 30=trenta, 100=cento",
        durations = "30=mezz'ora/mezzora/mezza ora, 90=un'ora e mezza/un'ora e mezzo",
    ),
    "pt" to RequestVocabulary(
        moods = mapOf(
            CHILL to "tranquil*, relaxante*, suave*, estudar, estudo, estudos, dormir, ler, concentração, sossegad*, descansar",
            WORKOUT to "treino, treinos, treinar, no treino, academia, corrida, exercício, exercícios, malhar, malhação, energétic*, " +
                "agitad*, musculação",
            SAD to "tristes, tristeza, chorar, melancoli*, saudade, saudades, chuva, sofrência, nostalgi*",
            HAPPY to "animad*, felizes, alegres, festa, festas, sentir se bem, bom humor, alto astral, dançar, verão, divertid*, boas vibrações",
            FAVORITES to "favorit*, preferid*, que eu gosto, eu gosto",
            MOST_PLAYED to "mais tocad*, mais ouvid*, mais escutad*, mais reproduzid*",
            RECENT to "adicionad* recentemente, recentemente adicionad*, recém adicionad*, últimas adicionadas",
            RECENTLY_PLAYED to "tocad* recentemente, ouvid* recentemente, reproduzid* recentemente, recém tocad*",
            UNPLAYED to "nunca tocad*, nunca ouvid*, nunca ouvi, nunca escutad*, não ouvid*, não tocad*",
            DISCOVERY to "descobrir, descobertas, aleatóri*, surpreenda",
        ),
        exclude = "sem, exceto, não, nada de, tirando, a não ser, tudo menos, em vez de, não gosto de",
        excludeOne = "não muito, não tão, nada muito",
        only = "somente, apenas, só quero, só toca, só músicas, nada além de",
        like = "parecido com, parecida com, parecidos com, parecidas com, semelhante a, no estilo de, no estilo do",
        and = "ou, nem",
        turn = "mas, pra, com, da, do, dos, das, mais, quero, toca, toque, coloca",
        filler = "o, os, as, um, uma, na, nas, nos, em, eu, minha, minhas, meu, meus, música, músicas, canção, canções, faixa, " +
            "faixas, tudo, alguma, algumas, ouvir, escutar, tocar, colocar, ano, década, no carro, no trabalho, sucessos, seja, sejam",
        decades = "anos cinquenta, sessenta, , oitenta",
        decadeOpening = "anos, dos anos, nos anos, década de",
        yearBefore = "antes de, antes dos",
        yearAfter = "depois de, depois dos, após",
        yearSince = "desde, a partir de",
        yearUntil = "até",
        yearTo = "a, até",
        yearBetween = "entre",
        songs = "música, músicas, faixa, faixas, canções",
        hours = "hora, horas",
        minutes = "minuto, minutos",
        numbers = "1=uma/um, 2=duas/dois, 3=três, 4=quatro, 5=cinco, 6=seis, 10=dez, 15=quinze, 20=vinte, 25=vinte e cinco, 30=trinta, 100=cem",
        durations = "30=meia hora, 90=uma hora e meia",
    ),
    "ru" to RequestVocabulary(
        moods = mapOf(
            CHILL to "спокойн*, расслаб*, учёб*, учиться, учить, сна, спать, засып*, медитац*, тих*, уютн*, чтени*, концентрац*, " +
                "релакс*, отдых*, нежн*",
            WORKOUT to "тренировк*, трениров*, спорт*, бег, бега, бегать, пробежк*, бодр*, энергичн*, мотивац*, качалк*, фитнес*",
            SAD to "грустн*, печальн*, меланхол*, плакать, дожд*, тоск*, расставани*, одиночеств*, ностальг*",
            HAPPY to "весел*, радост*, позитив*, вечеринк*, праздник*, танц*, счастлив*, летн*, хорош* настроени*, бодр*, солнечн*, тусовк*",
            FAVORITES to "любим*, избранн*, понравивш*, мне нравятся, мне нравится, которые мне нравятся",
            MOST_PLAYED to "сам* прослушиваем*, сам* проигрываем*, сам* прослушанн*, чаще всего слушаю",
            RECENT to "недавно добавленн*, последние добавленные, новинк*",
            RECENTLY_PLAYED to "недавно прослушанн*, недавно проигранн*, недавно слушал*",
            UNPLAYED to "не прослушанн*, непрослушанн*, не слушал*, никогда не слушал*, ни разу не слушал*",
            DISCOVERY to "случайн*, открыть, удиви, новое, новые, новую",
        ),
        exclude = "без, кроме, не, исключая, исключить, за исключением, никакого, никаких, всё кроме, вместо, не люблю, не нравится",
        excludeOne = "не слишком, не очень, не сильно, не такой, не такая, не такое, не такие",
        only = "только, исключительно, ничего кроме, лишь",
        like = "как, похоже на, похожее на, похожие на, похожая на, похожий на, похожую на, в стиле, вроде, типа, наподобие",
        and = "и, или, либо, ни",
        turn = "но, а, для, с, со, от, из, под, включи, поставь, хочу, больше",
        filler = "в, на, к, за, по, я, мне, мой, моя, мои, моё, это, что, музыка, музыки, музыку, музыкой, песня, песни, песен, " +
            "песню, песнями, трек, трека, треки, треков, композиция, композиции, композиций, все, всё, всю, вся, весь, любые, любую, " +
            "что нибудь, что то, послушать, слушать, пожалуйста, год, года, году, годов, годы, лет, плейлист, микс, группа, группы, " +
            "исполнителя, хиты, хитов, пусть, играет, сыграй, настроение",
        decades = "пятидесятые/пятидесятых, шестидесятые/шестидесятых, семидесятые/семидесятых, восьмидесятые/восьмидесятых, " +
            "девяностые/девяностых, нулевые/нулевых",
        decadeEnding = "е, х, ые, ых, ми",
        yearBefore = "до, раньше, старше",
        yearAfter = "после, позже, новее",
        yearSince = "с, начиная с",
        yearUntil = "по",
        yearTo = "до, по",
        yearBetween = "между",
        songs = "песня, песни, песен, песню, трек, трека, треки, треков, композиции, композиций",
        hours = "час, часа, часов, ч",
        minutes = "минута, минуты, минут, минуту, мин",
        numbers = "1=один/одна/одну, 2=два/две, 3=три, 4=четыре, 5=пять, 6=шесть, 10=десять, 15=пятнадцать, 20=двадцать, " +
            "25=двадцать пять, 30=тридцать, 40=сорок, 50=пятьдесят, 100=сто",
        durations = "30=полчаса, 60=час, 90=полтора часа",
    ),
    "cs" to RequestVocabulary(
        moods = mapOf(
            CHILL to "pohod*, klidn*, klid, relax*, odpočin*, uklidňuj*, učení, učit, studium, spánek, spaní, usínání, čtení, soustředění, jemn*",
            WORKOUT to "cvičení, cvičit, trénink*, posilovn*, posilován*, běh, běhání, sport*, energick*, motivačn*",
            SAD to "smutn*, melanchol*, pláč, plakat, deštiv*, nostalgi*, rozchod*, osaměl*",
            HAPPY to "vesel*, šťastn*, dobr* nálad*, oslav*, tanec, tancovat, letní, radostn*, zábavn*",
            FAVORITES to "oblíben*, líbí",
            MOST_PLAYED to "nejhranějš*, nejposlouchanějš*, nejpřehrávanějš*, nejčastěji hran*, nejvíc hran*",
            RECENT to "nedávno přidan*, naposledy přidan*, nově přidan*, nejnovějš*",
            RECENTLY_PLAYED to "nedávno hran*, naposledy hran*, nedávno přehran*, nedávno poslouchan*",
            UNPLAYED to "nikdy nehran*, ještě nehran*, nepřehran*, nikdy neposlouchan*",
            DISCOVERY to "objev*, náhodn*, překvap*",
        ),
        exclude = "bez, kromě, nechci, žádný, žádná, žádné, žádnou, vyjma, s výjimkou, místo",
        excludeOne = "ne příliš, ne moc",
        only = "jen, jenom, pouze, výhradně",
        like = "jako, podobn* jako, podobn*, ve stylu",
        and = "a, i, nebo, ani, či",
        turn = "ale, pro, s, se, od, z, ze, na, k, ke, ku, hraj, pusť, zahraj, víc, více, chci",
        filler = "hudba, hudbu, hudby, hudbou, píseň, písně, písní, písnička, písničky, písniček, skladba, skladby, skladeb, " +
            "všechno, všechny, vše, něco, prosím, poslouchat, přehrát, rok, roku, rokem, roky, léta, let, letech, kapela, kapely, interpret, " +
            "interpreta, seznam, mi, moje, moji, v, ve, do, hity",
        decades = "padesátá/padesátých, šedesátá/šedesátých, sedmdesátá/sedmdesátých, osmdesátá/osmdesátých, devadesátá/devadesátých",
        decadeEnding = "léta, let, letech",
        yearBefore = "před",
        yearAfter = "po",
        yearSince = "od",
        yearUntil = "do roku, až do",
        yearTo = "do, až, až do",
        yearBetween = "mezi",
        songs = "píseň, písně, písní, písničky, písniček, skladba, skladby, skladeb",
        hours = "hodina, hodiny, hodin, hodinu",
        minutes = "minuta, minuty, minut, minutu",
        numbers = "1=jedna/jednu/jeden, 2=dvě/dva, 3=tři, 4=čtyři, 5=pět, 6=šest, 10=deset, 15=patnáct, 20=dvacet, 25=dvacet pět, " +
            "30=třicet, 50=padesát, 100=sto",
        durations = "30=půl hodiny/půlhodina/půlhodinu, 60=hodina/hodinu, 90=hodinu a půl/hodina a půl",
    ),
    "sk" to RequestVocabulary(
        moods = mapOf(
            CHILL to "pokojn*, kľudn*, oddych*, upokojuj*, učenie, učiť, spánok, zaspávanie, čítanie, sústredenie",
            WORKOUT to "cvičenie, cvičiť, tréning*, posilňovn*, posilňovan*, beh, behanie, motivačn*",
            SAD to "plač, plakať, daždiv*, osamel*",
            HAPPY to "šťastn*, tancovať, letn*, zábavn*",
            FAVORITES to "obľúben*, páči, páčia",
            MOST_PLAYED to "najhranejš*, najpočúvanejš*, najprehrávanejš*, najčastejšie hran*, najviac hran*",
            RECENT to "nedávno pridan*, naposledy pridan*, novo pridan*, najnovš*",
            RECENTLY_PLAYED to "nedávno hran*, naposledy hran*, nedávno prehran*, nedávno počúvan*",
            UNPLAYED to "nikdy nehran*, ešte nehran*, neprehran*, nikdy nepočúvan*",
            DISCOVERY to "objav*, prekvap*",
        ),
        exclude = "okrem, nie, nechcem, žiadny, žiadna, žiadne, žiadnu, s výnimkou, namiesto",
        excludeOne = "nie príliš, nie veľmi",
        only = "iba, len, výlučne, nič iné ako",
        like = "ako, podobn* ako, v štýle",
        and = "alebo, ani, aj",
        turn = "ale, pre, so, zo, pusti, viac, chcem",
        filler = "pieseň, piesne, piesní, pesnička, pesničky, pesničiek, skladieb, všetko, všetky, niečo, prosím, počúvať, " +
            "prehrať, rokov, rokoch, zoznam, vo",
        decades = "päťdesiate/päťdesiatych, šesťdesiate/šesťdesiatych, sedemdesiate/sedemdesiatych, osemdesiate/osemdesiatych, " +
            "deväťdesiate/deväťdesiatych",
        decadeEnding = "roky, rokov, rokoch",
        yearBefore = "pred",
        yearAfter = "po",
        yearSince = "od",
        yearUntil = "do roku, až do",
        yearTo = "do, až, až do",
        yearBetween = "medzi",
        songs = "pieseň, piesne, piesní, pesničky, pesničiek, skladba, skladby, skladieb",
        hours = "hodina, hodiny, hodín, hodinu",
        minutes = "minúta, minúty, minút, minútu",
        numbers = "1=jedna/jednu/jeden, 2=dve/dva, 3=tri, 4=štyri, 5=päť, 6=šesť, 10=desať, 15=pätnásť, 20=dvadsať, " +
            "25=dvadsaťpäť, 30=tridsať, 50=päťdesiat, 100=sto",
        durations = "30=pol hodiny/polhodina/polhodinu, 60=hodina/hodinu, 90=hodinu a pol/hodina a pol",
    ),
    "nb" to RequestVocabulary(
        moods = mapOf(
            CHILL to "rolig*, avslappe*, dempet, dempede, studier, studere, lesing, søvn, sove, koselig*",
            WORKOUT to "trening, treningsøkt, trene, løpetur, løping, jogging, energisk*, livlig*, styrketrening",
            SAD to "trist, vemodig*, gråte, melankol*, ensom*, kjærlighetssorg",
            HAPPY to "fest, festen, føl deg bra, godt humør, livlig*, glade, danse, sommer, munter*",
            FAVORITES to "favoritt*, yndling*, jeg liker, som jeg liker",
            MOST_PLAYED to "mest spilt*, mest hørt*",
            RECENT to "nylig lagt til, sist lagt til, nyeste",
            RECENTLY_PLAYED to "nylig spilt*, sist spilt*, nylig hørt*",
            UNPLAYED to "aldri spilt*, aldri hørt*, ikke spilt*, ikke hørt*, uspilt*",
            DISCOVERY to "oppdag*, tilfeldig*, overrask*",
        ),
        exclude = "uten, unntatt, bortsett fra, ikke, aldri, ingen, i stedet for",
        excludeOne = "ikke så, ikke altfor",
        only = "bare, kun, utelukkende",
        like = "som, lignende, ligner på, i stil med",
        and = "og, eller",
        turn = "men, med, av, fra, spill, mer, vil ha, heller",
        filler = "en, et, ei, den, det, de, på, jeg, meg, min, mine, musikk, sang, sanger, sangene, låt, låter, låtene, alle, alt, " +
            "noe, vær så snill, høre, spille, spilleliste, år, årene, bandet, er",
        decades = "femtitallet, sekstitallet, syttitallet, åttitallet, nittitallet",
        decadeEnding = "tallet, talls, tall, tals",
        yearBefore = "før, eldre enn",
        yearAfter = "etter, nyere enn",
        yearSince = "siden, fra og med",
        yearUntil = "til og med, fram til, frem til",
        yearTo = "til",
        yearBetween = "mellom",
        songs = "sang, sanger, låt, låter",
        hours = "timer, timers",
        minutes = "minutt, minutter",
        numbers = "2=to, 3=tre, 4=fire, 5=fem, 6=seks, 10=ti, 15=femten, 20=tjue, 25=tjuefem, 30=tretti, 50=femti, 100=hundre",
        durations = "30=halvtime/halv time/en halvtime, 60=en time/1 time, 90=halvannen time",
    ),
    "in" to RequestVocabulary(
        moods = mapOf(
            CHILL to "santai, tenang, belajar, rileks, tidur, lembut, baca, membaca, konsentrasi, fokus, damai",
            WORKOUT to "olahraga, latihan, lari, berlari, semangat, bersemangat, energik, enerjik, senam",
            SAD to "sedih, galau, menangis, hujan, melankolis, patah hati, kesepian",
            HAPPY to "senang, bahagia, gembira, ceria, pesta, menari, joget, bersemangat",
            FAVORITES to "favorit*, kesukaan, yang saya suka, yang aku suka",
            MOST_PLAYED to "paling sering diputar, paling banyak diputar, sering diputar, paling sering didengar*",
            RECENT to "baru ditambahkan, baru saja ditambahkan, terakhir ditambahkan, terbaru",
            RECENTLY_PLAYED to "baru diputar, baru saja diputar, terakhir diputar, baru didengar*",
            UNPLAYED to "belum pernah diputar, tidak pernah diputar, belum diputar, belum pernah didengar*",
            DISCOVERY to "acak, jelajahi, temukan, kejutan",
        ),
        exclude = "tanpa, kecuali, selain, bukan, jangan, tidak, semua kecuali",
        excludeOne = "tidak terlalu, jangan terlalu, nggak terlalu, gak terlalu",
        only = "hanya, cuma",
        like = "seperti, mirip, mirip dengan, ala",
        and = "dan, atau",
        turn = "tapi, tetapi, untuk, dengan, dari, oleh, putar, putarkan, lebih, mau, ingin",
        filler = "musik, lagu, semua, segala, sesuatu, yang, di, ke, ini, itu, saya, aku, tolong, dengar, dengarkan, mendengarkan, " +
            "daftar, tahun, penyanyi, artis, buat, buatkan",
        decadeEnding = "an",
        yearBefore = "sebelum",
        yearAfter = "setelah, sesudah",
        yearSince = "sejak, mulai",
        yearUntil = "hingga, sampai",
        yearTo = "hingga, sampai, ke",
        yearBetween = "antara",
        songs = "lagu",
        hours = "jam",
        minutes = "menit",
        numbers = "1=satu, 2=dua, 3=tiga, 4=empat, 5=lima, 6=enam, 10=sepuluh, 15=lima belas, 20=dua puluh, 25=dua puluh lima, " +
            "30=tiga puluh, 50=lima puluh, 100=seratus",
        durations = "30=setengah jam, 60=sejam, 90=satu setengah jam",
    ),
    "tr" to RequestVocabulary(
        moods = mapOf(
            CHILL to "sakin*, huzur*, çalışmak, çalışma, çalışırken, ders, uyku, uyumak, uyurken, dinlenmek, dinlenirken, dinlendirici*, " +
                "rahatla*, yumuşak*, dingin*, okurken, odaklan*, gevşe*",
            WORKOUT to "antrenman*, spor, sporda, spor salonu, koşu, koşmak, koşarken, enerjik, hareketli*, tempolu*, motivasyon*, hızlı*",
            SAD to "hüzün*, üzgün*, ağlamak, ağla*, melankoli*, yağmur*, ayrılık*, yalnızlık*",
            HAPPY to "neşeli*, mutlu*, iyi hissettir*, parti, partisi, partilik, eğlence*, dans müziği, dans etmek, dans ederken, " +
                "yaz şarkıları, keyifli*, coşkulu*",
            FAVORITES to "favori*, sevdiğim*, en sevdiğim*, beğendiğim*, beğenilen*",
            MOST_PLAYED to "en çok çalınan*, en çok dinlenen*, en çok dinlediğim*, en çok çaldığım*",
            RECENT to "son eklenen*, en son eklenen*, yeni eklenen*, en yeni*",
            RECENTLY_PLAYED to "son çalınan*, son dinlenen*, son dinlediğim*, en son çalınan*, en son dinlediğim*",
            UNPLAYED to "hiç çalınma*, hiç dinleme*, hiç dinlenme*, dinlemediğim*, çalınmamış*, dinlenmemiş*",
            DISCOVERY to "keşfet*, rastgele, şaşırt*, yeni",
        ),
        excludeBefore = "olmadan, hariç, dışında, dışındaki, değil, olmasın, içermeyen, istemiyorum, istemem, sevmiyorum, yok, " +
            "'den başka, 'dan başka, 'ten başka, 'tan başka",
        only = "sadece, yalnızca, yalnız",
        likeBefore = "gibi, tarzı, tarzında, benzeri, benzer*, 'e benzer*, 'a benzer*, 'ye benzer*, 'ya benzer*, stilinde",
        and = "ve, veya, ya da, ile",
        turn = "ama, fakat, için, çal, istiyorum, daha",
        filler = "müzik, müziği, müzikler, şarkı, şarkılar, şarkısı, şarkıları, şarkıyı, parça, parçalar, parçaları, her, şey, şeyi, " +
            "hepsi, tüm, tümü, bütün, bir, bu, lütfen, dinlemek, dinle, dinlet, çalsın, liste, listesi, bana, benim, yıl, yılı, yılları, " +
            "yılların, yılında, dönem, dönemi, sanatçı, olsun, olan, tut, biraz, kadar, arası, nin, nın, nun, nün, yi, yı",
        decades = "elliler*/ellili*, altmışlar*/altmışlı*, yetmişler*/yetmişli*, seksenler*/seksenli*, doksanlar*/doksanlı*",
        decadeEnding = "lar*, ler*, li, lı, lu, lü",
        beforeYearEnding = "öncesi*, önce, 'den önce, 'dan önce, 'ten önce, 'tan önce, 'den önceki, 'dan önceki, yılından önce, yılı öncesi",
        afterYearEnding = "sonrası*, sonra, 'den sonra, 'dan sonra, 'ten sonra, 'tan sonra, 'den sonraki, 'dan sonraki, yılından sonra, yılı sonrası",
        sinceYearEnding = "'den beri, 'dan beri, 'ten beri, 'tan beri, 'den itibaren, 'dan itibaren, 'ten itibaren, 'tan itibaren, " +
            "'den bu yana, 'dan bu yana, yılından beri, yılından itibaren",
        untilYearEnding = "'e kadar, 'a kadar, 'ye kadar, 'ya kadar, yılına kadar",
        yearTo = "'den, 'dan, 'ten, 'tan, ile",
        songs = "şarkı, şarkılar, şarkısı, şarkılık, parça, parçalık",
        hours = "saat, saatlik",
        minutes = "dakika, dakikalık, dk",
        numbers = "1=bir, 2=iki, 3=üç, 4=dört, 5=beş, 6=altı, 10=on, 15=on beş, 20=yirmi, 25=yirmi beş, 30=otuz, 50=elli, 100=yüz",
        durations = "30=yarım saat/yarım saatlik, 90=bir buçuk saat/bir buçuk saatlik",
    ),
    "vi" to RequestVocabulary(
        moods = mapOf(
            CHILL to "thư giãn, êm dịu, êm ái, học bài, học tập, học, ngủ, để ngủ, nhẹ nhàng, yên tĩnh, đọc sách, tập trung, bình yên, thiền",
            WORKOUT to "tập luyện, tập thể dục, thể dục, tập gym, chạy bộ, sôi động, mạnh mẽ, năng lượng, thể thao",
            SAD to "nhạc buồn, hát buồn, khúc buồn, tâm trạng, thất tình, khóc, cô đơn",
            HAPPY to "vui tươi, vui vẻ, vui, sảng khoái, hạnh phúc, tiệc tùng, tiệc, bữa tiệc, mùa hè, phấn khởi, lễ hội",
            FAVORITES to "yêu thích, ưa thích",
            MOST_PLAYED to "nghe nhiều nhất, phát nhiều nhất",
            RECENT to "mới thêm, vừa thêm, thêm gần đây, mới nhất",
            RECENTLY_PLAYED to "nghe gần đây, phát gần đây, vừa nghe, mới nghe",
            UNPLAYED to "chưa nghe, chưa từng nghe, chưa bao giờ nghe, chưa phát",
            DISCOVERY to "khám phá, ngẫu nhiên, bất ngờ",
        ),
        exclude = "không, không có, không phải, không muốn, trừ, ngoại trừ, đừng phát, đừng mở, loại trừ, loại bỏ, tất cả trừ",
        excludeOne = "không quá, đừng quá",
        only = "chỉ nghe, chỉ phát, chỉ muốn, chỉ có, chỉ nhạc",
        like = "giống, giống như, tương tự, tương tự như, như, phong cách, kiểu",
        and = "và, hoặc, hay",
        turn = "nhưng, cho, với, để, của, mở, phát, muốn, nghe",
        filler = "nhạc, bài, hát, bài hát, ca khúc, tất cả, mọi thứ, gì đó, cái gì, tôi, mình, danh sách, năm, nghệ sĩ, ca sĩ, " +
            "ban nhạc, làm ơn, xin, vài, các, những, từ",
        decadeOpening = "những năm, thập niên, thập kỷ",
        yearBefore = "trước, trước năm",
        yearAfter = "sau, sau năm",
        yearSince = "kể từ, kể từ năm",
        yearUntil = "cho đến, đến năm",
        yearTo = "đến, tới, đến năm, tới năm",
        yearBetween = "giữa",
        songs = "bài, bài hát, ca khúc",
        hours = "giờ, tiếng",
        minutes = "phút",
        numbers = "1=một, 2=hai, 3=ba, 4=bốn, 5=năm, 6=sáu, 10=mười, 15=mười lăm, 20=hai mươi, 25=hai mươi lăm, 30=ba mươi, 50=năm mươi, 100=một trăm",
        durations = "30=nửa tiếng/nửa giờ, 90=một tiếng rưỡi",
    ),
    "ko" to RequestVocabulary(
        moods = mapOf(
            CHILL to "공부*, 여유*, 잔잔*, 편안*, 휴식, 수면, 조용*, 차분*, 집중, 독서, 감성*, 힐링, 명상",
            WORKOUT to "운동*, 헬스*, 러닝, 달리기, 조깅, 에너지*, 신나*, 활기*, 강렬*",
            SAD to "슬픈, 슬퍼*, 우울*, 이별, 눈물, 외로*, 그리움",
            HAPPY to "신나*, 파티*, 기분 좋*, 행복*, 즐거*, 여름, 흥겨*, 축제",
            FAVORITES to "좋아하는, 좋아요, 즐겨찾기, 최애",
            MOST_PLAYED to "많이 들은, 가장 많이 들은, 많이 재생*, 가장 많이 재생*, 자주 듣는",
            RECENT to "최근 추가*, 최근에 추가*, 새로 추가*, 최신",
            RECENTLY_PLAYED to "최근 들은, 최근에 들은, 최근 재생*, 최근에 재생*",
            UNPLAYED to "안 들은, 한 번도 안 들은, 듣지 않은, 들어보지 않은, 재생하지 않은",
            DISCOVERY to "새로운, 발견, 랜덤, 무작위",
        ),
        excludeBefore = "빼고, 빼줘, 제외, 제외하고, 제외한, 말고, 없이, 없는, 싫어, 아닌",
        only = "오직",
        likeBefore = "같은, 처럼, 비슷한, 비슷하게, 스타일, 스타일의",
        and = "그리고, 또는, 이랑, 하고, 와, 과, 랑",
        turn = "하지만, 그런데, 위한, 위해, 틀어줘, 들려줘, 재생해줘",
        filler = "음악, 노래, 곡, 곡들, 모든, 모두, 전부, 전체, 아무거나, 뭔가, 듣는, 듣고, 들을, 싶어, 싶은, 틀어, 재생, 재생목록, " +
            "플레이리스트, 제발, 년, 년도, 시대, 가수, 밴드, 아티스트, 히트곡, 에서, 으로, 부터, 까지, 추천, 추천해줘, 아침, 저녁, 늦은",
        decadeEnding = "년대",
        beforeYearEnding = "이전, 년 이전, 년도 이전, 년 전",
        sinceYearEnding = "이후, 년 이후, 년도 이후, 부터, 년 부터",
        untilYearEnding = "까지, 년 까지",
        yearTo = "부터, 에서",
        songs = "곡, 노래, 트랙",
        hours = "시간, 시간짜리",
        minutes = "분, 분짜리",
        numbers = "1=한, 2=두, 3=세, 4=네, 5=다섯, 6=여섯, 10=열, 20=스무",
        durations = "30=반시간, 60=한시간, 90=한 시간 반",
    ),
    "zh" to RequestVocabulary(
        moods = mapOf(
            CHILL to "学习, 惬意, 舒缓, 放松, 睡觉, 睡前, 助眠, 安静, 轻松, 休息, 冥想, 看书, 阅读, 平静, 治愈, 专注, 入睡, 轻柔",
            WORKOUT to "健身, 运动, 锻炼, 跑步, 活力, 动感, 激情, 有氧, 劲爆",
            SAD to "伤感, 悲伤, 难过, 忧郁, 失恋, 雨天, 下雨天, 伤心, 孤独, 分手",
            HAPPY to "好心情, 开心, 快乐, 派对, 聚会, 欢快, 高兴, 活力, 跳舞, 夏天, 愉快",
            FAVORITES to "喜欢的, 我喜欢, 我喜欢的, 收藏, 最爱, 最喜欢",
            MOST_PLAYED to "最常听, 最常播放, 播放最多, 听得最多, 听最多",
            RECENT to "最近添加, 最新添加, 新添加, 最新",
            RECENTLY_PLAYED to "最近播放, 最近听, 最近听过, 最近听的",
            UNPLAYED to "没听过, 没有听过, 从没听过, 从未播放, 未播放, 没播放过",
            DISCOVERY to "随机, 发现, 新歌, 惊喜",
        ),
        exclude = "不要, 不要听, 不想听, 不听, 除了, 没有, 不含, 排除, 别放, 别播, 别听, 不喜欢, 不是, 不带, 去掉, 除去",
        excludeOne = "不要太, 不太, 别太",
        excludeBefore = "除外, 以外, 之外",
        only = "只要, 只听, 只放, 只播放, 只想听",
        like = "像, 类似, 类似于, 听起来像",
        likeBefore = "风格, 一样, 那样, 那种, 差不多",
        and = "和, 或, 或者, 与, 以及, 还有, 跟, 及",
        turn = "但, 但是, 而是, 适合, 用于, 来点, 来一些, 播放, 我要, 想听, 更多",
        filler = "音乐, 歌, 歌曲, 曲子, 曲, 的, 听, 我, 我想, 我想听, 给我, 一些, 一点, 所有, 全部, 随便, 什么, 东西, 请, 麻烦, " +
            "时, 时候, 歌单, 年, 年份, 热门, 金曲, 歌手, 乐队, 来自, 是, 在, 里, 首, 放, 推荐, 早晨, 早上, 晚上, 夜晚, 深夜",
        decades = "五十年代, 六十年代, 七十年代, 八十年代, 九十年代",
        decadeEnding = "年代",
        yearBetween = "从",
        beforeYearEnding = "以前, 之前, 年 以前, 年 之前",
        afterYearEnding = "之后, 年 之后",
        sinceYearEnding = "以后, 以来, 年 以后, 年 以来",
        untilYearEnding = "为止, 年 为止",
        yearTo = "到, 至",
        songs = "首, 首歌, 首歌曲",
        hours = "小时, 个小时, 个钟头",
        minutes = "分钟",
        numbers = "20=二十, 30=三十, 50=五十",
        durations = "30=半小时/半个小时, 60=一小时/一个小时, 90=一个半小时, 120=两小时/两个小时, 180=三小时/三个小时",
    ),
    "ar" to RequestVocabulary(
        moods = mapOf(
            CHILL to "هادئ*, هدوء, دراسة, مذاكرة, استرخاء, نوم, راحة, تأمل, قراءة, تركيز, ناعم*, مريح*",
            WORKOUT to "تمارين, تمرين, رياض*, جري, ركض, حماس*, حيوية, طاقة, نشيط*",
            SAD to "حزين*, حزن, بكاء, كئيب*, مطر, وحدة, فراق, حنين",
            HAPPY to "حفلة, حفلات, سعيد*, سعادة, فرح*, مزاج رائع, مزاج جيد, بهجة, مرح*, رقص, صيف*, حيوية, مبهج*",
            FAVORITES to "مفضل*, أحبها, أعجبتني",
            MOST_PLAYED to "الأكثر تشغيلا, الأكثر استماعا, الأكثر سماعا",
            RECENT to "مضافة حديثا, مضافة مؤخرا, أضيفت حديثا, أضيفت مؤخرا, أحدث",
            RECENTLY_PLAYED to "شغلت مؤخرا, مشغلة مؤخرا, استمعت إليها مؤخرا",
            UNPLAYED to "لم أسمعها, لم تشغل, لم أستمع إليها",
            DISCOVERY to "اكتشف, عشوائي*, جديد*",
        ),
        exclude = "بدون, من دون, دون, ما عدا, عدا, إلا, باستثناء, ليس, ليست, لا, غير, بلا, لا أريد, لا تشغل",
        only = "فقط, حصرا, لا شيء سوى",
        like = "مثل, يشبه, تشبه, مشابه*, على غرار, بأسلوب",
        and = "و, أو, ولا",
        turn = "لكن, بل, ل, من, مع, أريد, شغل, مزيد",
        filler = "موسيقى, أغنية, أغاني, أغان, كل, جميع, شيء, بعض, في, على, إلى, عن, هذا, هذه, التي, الذي, لي, استمع, أسمع, تشغيل, " +
            "قائمة, من فضلك, رجاء, عام, سنة, سنوات, عقد, فنان, فرقة, صباح, أمسية, سهرة, مساء, ليل, ليلة, ما",
        decades = "خمسينيات/خمسينات, ستينيات/ستينات, سبعينيات/سبعينات, ثمانينيات/ثمانينات, تسعينيات/تسعينات, الألفينيات, " +
            "العشرية الثانية, العشرية الثالثة",
        yearBefore = "قبل, قبل عام",
        yearAfter = "بعد, بعد عام",
        yearSince = "منذ, منذ عام",
        yearUntil = "حتى",
        yearTo = "إلى, حتى",
        yearBetween = "بين",
        songs = "أغنية, أغاني, أغنيات, أغان",
        hours = "ساعة, ساعات",
        minutes = "دقيقة, دقائق",
        numbers = "3=ثلاث/ثلاثة, 4=أربع/أربعة, 5=خمس/خمسة, 10=عشر/عشرة, 20=عشرون/عشرين, 30=ثلاثون/ثلاثين, 50=خمسون/خمسين, 100=مئة/مائة",
        durations = "30=نصف ساعة, 60=ساعة, 90=ساعة ونصف, 120=ساعتين/ساعتان",
    ),
)
