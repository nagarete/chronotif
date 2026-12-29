// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** A few words in the schema `tools/definitions/build.py` writes, where [Dictionary] looks for its file. */
object DictionaryFixture {
    fun install(context: Context) {
        val dir = File(context.noBackupFilesDir, "definitions").apply { mkdirs() }
        val file = File(dir, "definitions-${Dictionary.ENGLISH.version}.db")
        file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            d.execSQL("CREATE TABLE meta (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
            d.execSQL("CREATE TABLE word (key TEXT NOT NULL, word TEXT NOT NULL, pos TEXT NOT NULL, ipa TEXT, senses TEXT NOT NULL, PRIMARY KEY (key, word, pos))")
            d.execSQL("CREATE TABLE form (form TEXT NOT NULL, key TEXT NOT NULL, PRIMARY KEY (form, key))")
            d.execSQL("CREATE TABLE synset (id INTEGER PRIMARY KEY, definition TEXT NOT NULL, example TEXT)")
            d.execSQL("INSERT INTO meta VALUES ('schema', '1'), ('version', '${Dictionary.ENGLISH.version}')")
            val synsets = listOf(
                1 to ("sloping land beside a body of water" to "they pulled the canoe up on the bank"),
                2 to ("a financial institution that accepts deposits" to "he cashed a check at the bank"),
                3 to ("a long ridge or pile" to null),
                4 to ("a supply or stock held in reserve" to null),
                5 to ("do business with a bank" to "Where do you bank?"),
                6 to ("web-footed long-necked typically gregarious migratory aquatic birds" to null),
                7 to ("move fast by using one's feet" to "Don't run, you'll trip!"),
                8 to ("the luck that comes from finding valuable things not sought for" to null),
                9 to ("a device that takes photographs" to null),
                10 to ("frozen dessert containing cream and sugar and flavoring" to null),
                11 to ("a domestic cat" to null),
                12 to ("between noon and midnight" to null),
            )
            for ((id, s) in synsets) d.execSQL("INSERT INTO synset VALUES (?, ?, ?)", arrayOf(id, s.first, s.second))
            val words = listOf(
                arrayOf("bank", "bank", "n", "bæŋk", "1,2,3,4"),
                arrayOf("bank", "bank", "v", null, "5"),
                arrayOf("goose", "goose", "n", "ɡus", "6"),
                arrayOf("run", "run", "v", "ɹʌn", "7"),
                arrayOf("serendipity", "serendipity", "n", "ˌsɛɹ.ənˈdɪp.ɪ.ti", "8"),
                arrayOf("camera", "camera", "n", null, "9"),
                arrayOf("ice cream", "ice cream", "n", null, "10"),
                arrayOf("cat", "cat", "n", null, "11"),
                arrayOf("p.m.", "p.m.", "r", null, "12"),
            )
            for (w in words) d.execSQL("INSERT INTO word VALUES (?, ?, ?, ?, ?)", w)
            d.execSQL("INSERT INTO form VALUES ('geese', 'goose'), ('ran', 'run')")
        }
    }

    /** One entry in the schema `build_glosses.py` writes, and the forms that lead to it with their ranks. */
    private class Row(val word: String, val other: String?, val reading: String?, val kinds: String, val senses: String, vararg val forms: Pair<String, Int>)

    fun installJapanese(context: Context) = glosses(context, Dictionary.JAPANESE, "definitions-ja",
        Row("食べる", null, "たべる", "v1", "v\tto eat\nv\tto live on (e.g. a salary)", "食べる" to 10, "たべる" to 30),
        Row("橋", null, "はし", "", "n\tbridge", "橋" to 5, "はし" to 25),
        Row("端", null, "はし", "", "n\tend; tip; edge\nn\tbeginning", "端" to 5, "はし" to 26),
        Row("箸", null, "はし", "", "n\tchopsticks", "箸" to 10, "はし" to 30),
        Row("コーヒー", "珈琲", null, "", "n\tcoffee", "こーひー" to 10, "珈琲" to 90),
        Row("猫", null, "ねこ", "", "n\tcat", "猫" to 7, "ねこ" to 27),
        Row("大学", null, "だいがく", "", "n\tuniversity; college", "大学" to 1, "だいがく" to 21),
        Row("勉強", null, "べんきょう", "vsn", "n\tstudy", "勉強" to 1, "べんきょう" to 21),
        Row("する", "為る", null, "vs", "v\tto do", "する" to 10, "為る" to 90),
        Row("舌", null, "した", "", "n\ttongue", "舌" to 10, "した" to 30),
        Row("麺", null, "めん", "", "n\tnoodles", "麺" to 10, "めん" to 30),
    )

    fun installChinese(context: Context) = glosses(context, Dictionary.CHINESE, "definitions-zh",
        Row("你好", null, "nǐ hǎo", "", "\thello; hi", "你好" to 189, "nihao" to 189),
        Row("大学", "大學", "dà xué", "", "\tuniversity; college", "大学" to 125, "大學" to 125, "daxue" to 125),
        Row("猫", "貓", "māo", "", "\tcat", "猫" to 131, "貓" to 131, "mao" to 131),
        Row("马", "馬", "mǎ", "", "\thorse", "马" to 101, "馬" to 101, "ma" to 101),
        Row("妈", "媽", "mā", "", "\tma; mom; mother", "妈" to 141, "媽" to 141, "ma" to 141),
        Row("们", "們", "men", "", "\tplural marker for pronouns", "们" to 150, "們" to 150, "men" to 150),
    )

    private fun glosses(context: Context, dictionary: Dictionary, folder: String, vararg rows: Row) {
        val file = File(File(context.noBackupFilesDir, folder).apply { mkdirs() }, "definitions-${dictionary.version}.db")
        file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            d.execSQL("CREATE TABLE meta (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
            d.execSQL("CREATE TABLE entry (id INTEGER PRIMARY KEY, word TEXT NOT NULL, other TEXT, reading TEXT, kinds TEXT NOT NULL, senses TEXT NOT NULL)")
            d.execSQL("CREATE TABLE form (form TEXT NOT NULL, rank INTEGER NOT NULL, id INTEGER NOT NULL, PRIMARY KEY (form, rank, id))")
            d.execSQL("INSERT INTO meta VALUES ('schema', '2'), ('version', '${dictionary.version}')")
            rows.forEachIndexed { id, r ->
                d.execSQL("INSERT INTO entry VALUES (?, ?, ?, ?, ?, ?)", arrayOf(id, r.word, r.other, r.reading, r.kinds, r.senses))
                for ((form, rank) in r.forms) d.execSQL("INSERT INTO form VALUES (?, ?, ?)", arrayOf(form, rank, id))
            }
        }
    }
}
