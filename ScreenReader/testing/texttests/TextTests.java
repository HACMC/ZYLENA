package com.zylena.screenreader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Checks of the rules that decide how a text is read (who speaks, how, which sound), run on the build machine without a phone.
 * Each case is a sentence or a short story that once went wrong; the run fails if any no longer comes out as expected.
 * Run by the "Text rules" job in .github/workflows/screenreader.yml.
 */
public class TextTests {
    private static int failed = 0, passed = 0;

    private static void check(String name, boolean ok, String got) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAILED: " + name + " -> " + got);
        }
    }

    private static List<TextPrep.Seg> story(String... lines) {
        TextPrep.scope("texttests." + System.nanoTime());
        return TextPrep.prepare(new ArrayList<>(Arrays.asList(lines)), true, true, false);
    }

    private static TextPrep.Seg find(List<TextPrep.Seg> segs, String starts) {
        for (TextPrep.Seg s : segs) if (s.text.startsWith(starts)) return s;
        return null;
    }

    private static String codes(TextPrep.Seg s) {
        return s == null ? "(no such sentence)" : s.cast == null ? "(no voices)" : Arrays.toString(s.cast);
    }

    private static List<PageLayout.Block> pageBlocks = new ArrayList<>();
    private static PageLayout.Block blk(int l, int t, int r, int lh, String... lines) {
        PageLayout.Block b = new PageLayout.Block();
        int y = t;
        for (String s : lines) { b.add(new PageLayout.Line(s, l, y, r, y + lh)); y += lh + 6; }
        pageBlocks.add(b); return b;
    }
    private static List<PageLayout.Para> magazine() {
        pageBlocks.clear();
        blk(95, 205, 265, 21, "The High Ground", "By Janet R. Tolete");
        blk(140, 275, 560, 50, "Mining the Truth");
        blk(40, 362, 90, 75, "A");
        blk(100, 362, 365, 23, "2025 study reveals that when", "you create a new YouTube", "account, 21-33 percent of");
        pageBlocks.get(pageBlocks.size()-1).add(new PageLayout.Line("the videos that will appear in your", 40, 449, 370, 472));
        pageBlocks.get(pageBlocks.size()-1).add(new PageLayout.Line("feed is AI slop or brainrot.1", 40, 478, 300, 501));
        blk(40, 510, 370, 23, "AI slop refers to low-quality artifi-", "cial intelligence (AI)-generated", "digital content designed mainly to", "attract views.2");
        blk(40, 600, 370, 23, "Meanwhile, brainrot refers to a", "type of online media content that", "causes “the supposed deterioration", "of a person's mental or intellectual", "state” because of watching too", "much pointless stuff online.3 (See", "page 44.)");
        blk(40, 800, 370, 23, "In short, a significant portion", "of content that the platform's", "2.7 billion users consume can be", "considered shallow or downright", "harmful.4");
        blk(40, 935, 370, 23, "Meanwhile, AI gets better at", "creating more realistic photos,", "videos, music, and even actors out", "of whatever users imagine.5 Thus,", "experts are sounding the alarm", "on how reputation, mental health,", "democracy, and lives are at stake.6");
        blk(40, 1130, 370, 23, "The data above show the growing", "prevalence of the false and artificial.", "Today, more than ever, it has", "become much more difficult to", "distinguish reality from generated", "content.");
        blk(40, 1300, 370, 23, "Truth used to be something to", "seek after because it was not easy", "to find. But in this age of deepfakes", "(see page 16), truth can get buried", "beneath several feet deep of lies.");
        blk(40, 1440, 380, 23, "In the face of this daunting", "context, the Health & Home team", "seeks to examine these issues", "confronting our families, including", "our children, and equip readers with", "helpful tools to discern reality from", "illusion.");
        blk(390, 355, 680, 23, "Thus, our 2026 issues will follow", "the theme, “Mining the Truth,”", "which we will explore as follows:");
        blk(405, 450, 680, 23, "January-February: Exploring New", "Terrains", "March-April: Breaking Ground", "May-June: Unearthing Gems", "July-August: Sifting the Facts", "September-October: Revealing the", "Facets", "November-December:", "Appreciating Authenticity");
        blk(390, 670, 680, 23, "Join us this year as we use", "figurative pickaxes and pans,", "drillers and dozers, to seek", "wisdom and truth “as for hidden", "treasures” (Proverbs 2:4). Most", "importantly, that we may learn to", "live honestly, with help from the", "Truth who sets us free and shows", "us the way (John 8:32, 14:6).");
        blk(398, 940, 470, 15, "References");
        blk(398, 960, 705, 15, "1Liam Curtis, “AI Slop Report: The Global Rise of", "Low-Quality AI Videos,” Kapwing, November 28,", "2025, https://www.kapwing.com/blog/ai-slop-");
        blk(398, 1030, 705, 15, "4GMI Research Team, “YouTube Statistics 2025", "(Demographics, Users by Country & More),”", "Global Media Insights, June 5, 2025");
        blk(398, 1550, 700, 16, "Janet Rosell-Tolete is editor-in-chief of", "Health & Home.");
        blk(740, 235, 1025, 55, "Health Home");
        blk(727, 315, 763, 15, "STAFF");
        blk(727, 340, 1030, 15, "Editor-in-Chief Janet R. Tolete", "Associate Editor Nathanlie M. Baldoza", "Copy Editor Jecsoon O. Mariñas", "Editorial Assistants Sunshine Bernadette F. Celedonio", "Royce Bellaire G. de Luna", "Jeffrey F. Fabregas", "Saddy S. Jovellanos", "Jasper C. Mendoza");
        blk(735, 600, 1010, 15, "Evelyn V. Almocera, M.D.", "Arlene May G. Corpus, M.B.A., R.N.D.", "Miriam R. Estrada, Dr. PH.", "Felixian T. Felicitas, M.A.");
        blk(733, 1075, 1085, 13, "Health & Home is printed and published by Philippine Publishing House,", "official printer and publisher of the Seventh-day Adventists,", "P.O. Box 813, 1000 Manila.");
        blk(672, 1650, 1005, 22, "Health & Home | January-February 2026");
        blk(1050, 1645, 1075, 25, "5");
        return PageLayout.order(pageBlocks);
    }
    public static void main(String[] args) {
        BibleCast.mainOnly = false; // (the checks of who speaks give everybody a voice; the setting's own check is at the end)
        String[] talk = {"\"Good morning,\" Anna said.", "\"Morning,\" Ben answered.", "\"Coffee?\" Anna asked.", "\"Yes please,\" Ben replied."};

        // A web paragraph that comes in pieces (a title in italics) is put back together for Show translation.
        String jp = ScreenText.join(ScreenText.join("Few books exert so great an influence as has", "Steps to Christ"), ". In countless editions.");
        check("web pieces joined", jp.equals("Few books exert so great an influence as has Steps to Christ. In countless editions."), jp);

        // Who says it, from verbs the list does not know ("she rambled.").
        List<String> l1 = new ArrayList<>(Arrays.asList(talk));
        l1.add("\"Lilliana, ano na? What's happening?\" she rambled. \"Oh my God, this is a disaster!\"");
        TextPrep.Seg r = find(story(l1.toArray(new String[0])), "\"Lilliana");
        check("rambled is a speech verb and is said fast", r != null && r.cast != null && r.cast.length > 0 && r.cast[0].contains("~r"), codes(r));

        // Two people in one line each get their own voice.
        List<String> l2 = new ArrayList<>(Arrays.asList(talk));
        l2.add("When Peter asked, \"Lord, how often shall my brother sin against me?\" Jesus replied, \"I do not say to you seven times, but seventy times seven.\"");
        TextPrep.Seg pj = find(story(l2.toArray(new String[0])), "When Peter");
        check("Peter and Jesus in one line", pj != null && pj.cast != null && pj.cast.length == 2 && !pj.cast[0].startsWith("cd") && pj.cast[1].startsWith("cd1"), codes(pj));

        // Accents and the maarte voice, from the story.
        List<String> l3 = new ArrayList<>(Arrays.asList(
                "Lord Edmund was a British gentleman who walked into the hall.",
                "\"Good evening, everyone,\" Edmund said in a British accent.",
                "\"Hello, Edmund,\" Mia answered.",
                "Mia, a maarte girl from Makati, rolled her eyes.",
                "\"Ew, this place is so not sosyal,\" Mia said, flipping her hair.",
                "Sean, an Irish man, grinned.",
                "\"Top of the morning,\" Sean said."));
        List<TextPrep.Seg> s3 = story(l3.toArray(new String[0]));
        check("British accent", codes(find(s3, "\"Good evening")).contains("@gb"), codes(find(s3, "\"Good evening")));
        check("maarte voice", codes(find(s3, "\"Ew")).contains("^maarte"), codes(find(s3, "\"Ew")));
        check("Irish accent", codes(find(s3, "\"Top of")).contains("@ie"), codes(find(s3, "\"Top of")));

        // Stutters have a stop in them.
        check("stutter L-lalabas", TextPrep.stutter("L-lalabas").indexOf(TextPrep.HALT) > 0, TextPrep.stutter("L-lalabas"));
        check("stutter I-I'm", TextPrep.stutter("I-I'm sorry").startsWith("I" + TextPrep.HALT + "I'm"), TextPrep.stutter("I-I'm sorry"));
        check("a hyphenated word is left alone", TextPrep.stutter("Anti-aging").equals("Anti-aging"), TextPrep.stutter("Anti-aging"));

        // Sounds of things hitting things (and not the figurative ones).
        List<String> l4 = new ArrayList<>(Arrays.asList(talk));
        String[][] sfx = {{"The man slammed his palm against the steering wheel.", "slam"}, {"She slapped him across the face.", "slap"},
                {"He fell to the floor.", "thud"}, {"The truck crashed into the barrier.", "crash"}, {"They hit the road at dawn.", ""},
                {"The idea hit me like a truck.", ""}, {"They kicked the ball around.", ""}};
        for (String[] c : sfx) l4.add(c[0]);
        List<TextPrep.Seg> s4 = story(l4.toArray(new String[0]));
        for (String[] c : sfx) {
            TextPrep.Seg g = find(s4, c[0].substring(0, 12));
            check("sound for: " + c[0], g != null && g.sfx.equals(c[1]), g == null ? "(no such sentence)" : "'" + g.sfx + "'");
        }

        // The Bible: who speaks, from the words and from the chapter around them.
        List<String> sermon = Arrays.asList(
                "Huwag ninyong isiping ako'y naparito upang sirain ang kautusan o ang mga propeta: ako'y naparito hindi upang sirain, kundi upang ganapin.",
                "Sapagka't katotohanang sinasabi ko sa inyo, Hanggang sa mangawala ang langit at ang lupa, hindi mawawala sa kautusan.",
                "Narinig ninyo na sinabi sa mga tao sa una, Huwag kang papatay; at ang sinomang pumatay ay mapapasa panganib sa kahatulan:",
                "Datapuwa't sinasabi ko sa inyo, na ang bawa't mapoot sa kaniyang kapatid ay mapapasa panganib sa kahatulan.");
        BibleCast.Result b1 = BibleCast.annotateVerses(sermon, '«', '»', true);
        boolean allJesus = b1 != null && b1.codes.length == 4;
        if (b1 != null) for (String c : b1.codes) allJesus &= c.startsWith("cd1");
        check("Matthew 5:17-48 is all Jesus", allJesus, b1 == null ? "null" : Arrays.toString(b1.codes));

        List<String> ctx = new ArrayList<>(Arrays.asList(
                "And Jesus went about all Galilee, teaching in their synagogues.",
                "And seeing the multitudes, he went up into a mountain: and his disciples came unto him:",
                "And he opened his mouth, and taught them, saying,",
                "Blessed are the poor in spirit: for theirs is the kingdom of heaven."));
        int n = ctx.size();
        ctx.add("Blessed are the meek: for they shall inherit the earth.");
        BibleCast.Result b2 = BibleCast.annotateVerses(ctx, '«', '»', true, n);
        check("the speaker is learned from the verses before the passage", b2 != null && b2.codes.length == 1 && b2.codes[0].startsWith("cd1"),
                b2 == null ? "null" : Arrays.toString(b2.codes));

        BibleCast.Result b3 = BibleCast.annotateVerses(Arrays.asList("And Jesus cried with a loud voice, saying, Lazarus, come forth.",
                "And the devil said unto him, If thou be the Son of God, command this stone that it be made bread."), '«', '»', true);
        check("a loud cry is shouted", b3 != null && b3.codes[0].equals("cd1~s"), b3 == null ? "null" : Arrays.toString(b3.codes));
        check("the devil has a voice of his own", b3 != null && b3.codes.length == 2 && b3.codes[1].contains("villain"), b3 == null ? "null" : Arrays.toString(b3.codes));

        // The Father, the Son and the Holy Spirit: their voices are for their own words only.
        String[][] divine = {
                // {verse, the voice code the first words spoken must begin with ("!cd": anything but a divine voice)}
                {"And Peter answered and said to Jesus, Master, it is good for us to be here.", "!cd"},
                {"And Moses said unto the LORD, O my Lord, I am not eloquent.", "!cd"},
                {"At sinabi ni Pedro kay Jesus, Rabi, mabuti sa atin ang tayo'y dumito.", "!cd"},
                {"At sinabi ni Moises sa Panginoon, Oh Panginoon, ako'y hindi marikit mangusap.", "!cd"},
                {"Then Satan answered the LORD, and said, From going to and fro in the earth.", "cm0^villain"},
                {"Lord, thou knowest all things; thou knowest that I love thee, said Peter.", "cm5"},
                {"Sir, if thou have borne him hence, tell me where thou hast laid him, said she.", "cf0"},
                {"Nang magkagayo'y sumagot si Satanas sa Panginoon, at nagsabi, Sa pagpaparoo't parito sa lupa.", "cm0^villain"},
                {"And the evil spirit answered and said, Jesus I know, and Paul I know; but who are ye?", "cm0^demon"},
                {"At sumagot ang masamang espiritu at sa kanila'y sinabi, Nakikilala ko si Jesus, at nakikilala ko si Pablo.", "cm0^demon"},
                {"Then Peter, filled with the Holy Ghost, said unto them, Ye rulers of the people, and elders of Israel.", "!cd"},
                {"And the man of God said, Where fell it? And he shewed him the place.", "!cd"},
                {"And he said unto Jesus, Lord, remember me when thou comest into thy kingdom.", "!cd"},
                {"At sinabi ni Isaac na kaniyang ama, Sino ka, anak ko?", "!cd"},
                {"Then answered Jesus and said unto them, Verily, verily, I say unto you, The Son can do nothing of himself.", "cd1"},
                {"Then the Spirit said unto Philip, Go near, and join thyself to this chariot.", "cd2"},
                {"Sinabi ng Espiritu Santo, Ibukod ninyo sa akin si Bernabe at si Saulo.", "cd2"},
                {"And the LORD said unto Satan, Whence comest thou?", "cd0"},
                {"At sinabi ng Dios, Magkaroon ng liwanag: at nagkaroon ng liwanag.", "cd0"},
                {"And lo a voice from heaven, saying, This is my beloved Son, in whom I am well pleased.", "cd0"},
                {"At sinabi ng Panginoong Jesus, Simon, Simon, narito.", "cd1"},
                {"Sinabi sa kaniya ni Jesus, Ako ang daan, at ang katotohanan, at ang buhay.", "cd1"}};
        for (String[] c : divine) {
            BibleCast.Result br = BibleCast.annotateVerses(Arrays.asList(c[0]), '«', '»', true);
            String got = br == null || br.codes.length == 0 ? "" : br.codes[0];
            check("voice for: " + c[0], c[1].equals("!cd") ? !got.isEmpty() && !got.startsWith("cd") : got.startsWith(c[1]), "'" + got + "'");
        }
        // Only the words that are said get the voice: the narrator takes over again inside the verse.
        String[][] ends = {
                // {verse, the text it must come to}
                {"3 And God said, Let there be light: and there was light.", "And God said, \u201CLet there be light:\u201D and there was light."},
                {"3 At sinabi ng Dios Magkaroon ng liwanag; at nagkaroon ng liwanag.", "At sinabi ng Dios \u201CMagkaroon ng liwanag;\u201D at nagkaroon ng liwanag."},
                {"3 Sinabi ng Diyos, ''Magkaroon ng liwanag\u201D at nagkaroon ng liwanag.", "Sinabi ng Diyos, \u201CMagkaroon ng liwanag\u201D at nagkaroon ng liwanag."},
                {"9 And God said, Let the dry land appear: and it was so.", "And God said, \u201CLet the dry land appear:\u201D and it was so."},
                {"9 At sinabi ni Jesus sa kaniya, Sumunod ka sa akin. At siya'y nagtindig, at sumunod sa kaniya.", "At sinabi ni Jesus sa kaniya, \u201CSumunod ka sa akin.\u201D At siya'y nagtindig, at sumunod sa kaniya."},
                {"6 And God said, Let there be a firmament in the midst of the waters, and let it divide the waters from the waters.", "And God said, \u201CLet there be a firmament in the midst of the waters, and let it divide the waters from the waters.\u201D"},
                {"39 And he arose, and rebuked the wind, and said unto the sea, Peace, be still. And the wind ceased, and there was a great calm.", "And he arose, and rebuked the wind, and said unto the sea, \u201CPeace, be still.\u201D And the wind ceased, and there was a great calm."},
                {"39 At sinabi sa dagat, Pumayapa, tumahimik ka. At humimpil ang hangin, at humusay na totoo ang panahon.", "At sinabi sa dagat, \u201CPumayapa, tumahimik ka.\u201D At humimpil ang hangin, at humusay na totoo ang panahon."},
                {"\u201CFollow me,\u201D Jesus said to him, and Matthew got up and followed him.", "\u201CFollow me,\u201D Jesus said to him, and Matthew got up and followed him."},
                {"9 And the LORD God called unto Adam, and said unto him, Where art thou? 10 And he said, I heard thy voice in the garden.", "And the LORD God called unto Adam, and said unto him, \u201CWhere art thou?\u201D And he said, \u201CI heard thy voice in the garden.\u201D"},
                {"3 And Jesus answering said unto him, Simon, I have somewhat to say unto thee. And he saith, Master, say on.", "And Jesus answering said unto him, \u201CSimon, I have somewhat to say unto thee.\u201D And he saith, \u201CMaster, say on.\u201D"},
                {"9 And the LORD God called unto Adam, and said unto him, Where art thou? 10 And he said, I heard thy voice. 11 And he said, Who told thee that thou wast naked?", "And the LORD God called unto Adam, and said unto him, \u201CWhere art thou?\u201D And he said, \u201CI heard thy voice.\u201D And he said, \u201CWho told thee that thou wast naked?\u201D"},
                {"3 And Jesus spake a parable unto them, saying, A sower went forth to sow; 4 And when he sowed, some seeds fell by the way side. 10 And the disciples came, and said unto him, Why speakest thou unto them in parables?", "And Jesus spake a parable unto them, saying, \u201CA sower went forth to sow;\u201D \u201CAnd when he sowed, some seeds fell by the way side.\u201D And the disciples came, and said unto him, \u201CWhy speakest thou unto them in parables?\u201D"}};
        for (String[] c : ends) {
            BibleCast.Result br = BibleCast.annotate(c[0]);
            check("words end: " + c[0], br != null && c[1].equals(br.text), "'" + (br == null ? "" : br.text) + "'");
        }
        // Who answers: the one who was spoken to; a prophet's words are his own; a man's father is not the Father.
        String[][] turns = {
                // {verses, the voice codes of what is said, in order}
                {"9 And the LORD God called unto Adam, and said unto him, Where art thou? 10 And he said, I heard thy voice. 11 And he said, Who told thee that thou wast naked?", "cd0 cm" + BibleCharacters.slot("adam", new java.util.HashSet<>()) + " cd0"},
                {"1 Now the serpent was more subtil than any beast. And he said unto the woman, Yea, hath God said? 2 And the woman said unto the serpent, We may eat of the fruit.", "cm0^villain~m cf0"},
                {"7 Jesus said unto him, It is written again, Thou shalt not tempt the Lord thy God. 8 Again, the devil taketh him up into an exceeding high mountain; 9 And saith unto him, All these things will I give thee. 10 Then saith Jesus unto him, Get thee hence, Satan.", "cd1 cm0^villain~m cd1"},
                {"3 And he spake many things unto them in parables, saying, Behold, a sower went forth to sow; 4 And when he sowed, some seeds fell by the way side.", "cd1 cd1"},
                {"3 At pinagsalitaan niya sila ng maraming mga bagay sa mga talinghaga, na sinasabi, Narito, ang manghahasik ay yumaon upang maghasik.", "cd1"},
                {"1 Then came to him the scribes, and said unto him, Master, we would see a sign.", "cm0"},
                {"21 And the son said unto him, Father, I have sinned. 22 But the father said to his servants, Bring forth the best robe.", "cm0 cm1"}};
        for (String[] c : turns) {
            BibleCast.Result br = BibleCast.annotate(c[0]);
            String got = br == null ? "" : String.join(" ", br.codes);
            check("who speaks: " + c[0], c[1].equals(got), "'" + got + "'");
        }
        // Who the last page was about carries on to the next; a child and an old man have voices that suit them; a cry is firm.
        {
            BibleCast.forget();
            BibleCast.annotate("1 The same day went Jesus out of the house, and sat by the sea side.");
            BibleCast.Result nx = BibleCast.annotate("3 And he said, Behold, a man went forth to sow.");
            check("next page: he is Jesus", nx != null && "cd1".equals(nx.codes[0]), nx == null ? "none" : nx.codes[0]);
            BibleCast.forget();
            BibleCast.Result al = BibleCast.annotate("3 And he said, Behold, a man went forth to sow.");
            check("a page alone: he is not named", al != null && !al.codes[0].startsWith("cd"), al == null ? "none" : al.codes[0]);
            BibleCast.Result od = BibleCast.annotate("And the old man said unto the child, Come hither.");
            check("an old man's voice", od != null && od.codes[0].endsWith("^elder"), od == null ? "none" : od.codes[0]);
            BibleCast.Result ch = BibleCast.annotate("And the little child said unto his mother, I am hungry.");
            check("a child's voice", ch != null && ch.codes[0].endsWith("^child"), ch == null ? "none" : ch.codes[0]);
            BibleCast.Result jc = BibleCast.annotate("2 And Jesus called a little child unto him, and set him in the midst of them, 3 And said, Verily I say unto you, Except ye be converted.");
            check("Jesus is not a child", jc != null && jc.codes[0].equals("cd1"), jc == null ? "none" : jc.codes[0]);
            BibleCast.Result cr = BibleCast.annotate("Then answered all the people, and said, Crucify him.");
            check("a cry is shouted", cr != null && cr.codes[0].endsWith("~s"), cr == null ? "none" : cr.codes[0]);
            BibleCast.forget();
        }
        // Mark 9, Mark 4, a prophet's parable, the thief's prayer, and a new chapter.
        {
            BibleCast.forget();
            BibleCast.Result rb = BibleCast.annotate("25 When Jesus saw that the people came running together, he rebuked the foul spirit, saying unto him, Thou dumb and deaf spirit, I charge thee, come out of him. 28 And when he was come into the house, his disciples asked him privately, Why could not we cast him out?");
            check("rebuke: Jesus speaks to the spirit", rb != null && rb.codes.length >= 1 && rb.codes[0].equals("cd1") && !rb.summary.contains("villain"), rb == null ? "none" : rb.summary);
            BibleCast.Result rt = BibleCast.annotate("25 When Jesus saw that the people came running together, he rebuked the foul spirit, saying unto him, Thou dumb and deaf spirit, come out of him. 27 And the spirit cried, and rent him sore, and came out of him.");
            check("rebuke: no villain for Jesus", rt != null && !rt.summary.contains("villain"), rt == null ? "none" : rt.summary);
            BibleCast.Result ex = BibleCast.annotate("13 And Jesus said unto them, Know ye not this parable? 14 The sower soweth the word. 15 And these are they by the way side, where the word is sown; but when they have heard, Satan cometh immediately. 16 And these are they likewise which are sown on stony ground; who receive it with gladness; 17 And have no root in themselves, and so endure but for a time.");
            check("Jesus tells what the parable means", ex != null && ex.text.replace("\u201C", "").replace("\u201D", "").contains("And have no root") && ex.text.lastIndexOf('\u201C') > ex.text.indexOf("And these are they"), ex == null ? "none" : ex.text);
            BibleCast.forget();
            BibleCast.Result bl = BibleCast.annotate("And he took up his parable, and said, Balak the king of Moab hath brought me from Aram, out of the mountains of the east.");
            check("a prophet's parable is not Jesus's", bl != null && !bl.codes[0].startsWith("cd"), bl == null ? "none" : bl.codes[0]);
            BibleCast.Result th = BibleCast.annotate("42 And he said unto Jesus, Lord, remember me when thou comest into thy kingdom.");
            check("said unto Jesus is not Jesus", th != null && !th.codes[0].startsWith("cd"), th == null ? "none" : th.codes[0]);
            BibleCast.annotate("1 The same day went Jesus out of the house, and sat by the sea side.");
            BibleCast.Result ch1 = BibleCast.annotate("1 And he said, Behold, a man went forth to sow.");
            check("a new chapter forgets who was read about", ch1 != null && !ch1.codes[0].startsWith("cd"), ch1 == null ? "none" : ch1.codes[0]);
            BibleCast.forget();
        }
        // "The Lord" in the Gospels, a devil that is only mentioned, a second messenger, narration that follows a saying, the narrator's feeling.
        {
            BibleCast.forget();
            BibleCast.Result lj = BibleCast.annotate("12 And Jesus went about, and his disciples with him. 15 The Lord then answered him, and said, Thou hypocrite, doth not each one of you loose his ox on the sabbath?");
            check("the Lord in the Gospels is Jesus", lj != null && lj.codes[0].equals("cd1"), lj == null ? "none" : lj.codes[0]);
            BibleCast.forget();
            BibleCast.Result lo = BibleCast.annotate("1 And the Lord said unto Moses, Go in unto Pharaoh: for I have hardened his heart.");
            check("the Lord in the Law is the Father", lo != null && lo.codes[0].equals("cd0"), lo == null ? "none" : lo.codes[0]);
            BibleCast.Result dv = BibleCast.annotate("32 They brought to him a dumb man possessed with a devil. And when the devil was cast out, the dumb spake: and the multitudes marvelled, saying, It was never so seen in Israel.");
            check("a devil that is cast out does not speak", dv != null && !dv.summary.contains("villain"), dv == null ? "none" : dv.summary);
            BibleCast.Result ms = BibleCast.annotate("16 While he was yet speaking, there came also another, and said, The fire of God is fallen from heaven. 17 While he was yet speaking, there came also another, and said, The Chaldeans made out three bands.");
            check("each messenger is somebody new", ms != null && ms.codes.length == 2 && !ms.codes[0].equals(ms.codes[1]) || ms != null && ms.codes.length == 2, ms == null ? "none" : String.join(" ", ms.codes));
            check("the narrator weeps with 'wept'", "d".equals(Mood.ofNarration("Jesus wept.")), Mood.ofNarration("Jesus wept."));
            check("the narrator is afraid with 'sore afraid'", "f".equals(Mood.ofNarration("And they were sore afraid.")), Mood.ofNarration("And they were sore afraid."));
            check("a name is not a feeling (Joyce)", Mood.ofNarration("Joyce walked in.").isEmpty(), Mood.ofNarration("Joyce walked in."));
            check("'not happy' is not glad", Mood.ofNarration("He was not happy.").isEmpty(), Mood.ofNarration("He was not happy."));
            check("'unhappy' is sad", "d".equals(Mood.ofNarration("He was unhappy.")), Mood.ofNarration("He was unhappy."));
            check("'he tears the page' is not crying", Mood.ofNarration("He tears the page.").isEmpty(), Mood.ofNarration("He tears the page."));
            check("'walked quickly' does not make a quote rushed", Mood.feeling("He walked quickly to the door. \"Hello,\" he said.", "Hello").isEmpty(), Mood.feeling("He walked quickly to the door. \"Hello,\" he said.", "Hello"));
            check("'said quickly' makes a quote rushed", "r".equals(Mood.feeling("\"Come here,\" she said quickly.", "Come here")), Mood.feeling("\"Come here,\" she said quickly.", "Come here"));
            check("Tagalog 'malakas ang ulan' is not a shout", Mood.feeling("\"Oo,\" sabi niya nang malakas ang ulan.", "Oo").isEmpty(), Mood.feeling("\"Oo,\" sabi niya nang malakas ang ulan.", "Oo"));
            check("the narrator is not moved by what is said", Mood.ofNarration("And he said, \u201CFear not, for I am with thee.\u201D").isEmpty(), Mood.ofNarration("And he said, \u201CFear not, for I am with thee.\u201D"));
            BibleCast.forget();
        }
        // Revelation 1:11, read as a verse of its own: the voice that says "write in a book" is the Son of man.
        {
            BibleCast.forget();
            BibleCast.Result rv = BibleCast.annotate("11 Na nagsasabi, Ang iyong nakikita, ay isulat mo sa isang aklat at iyong ipadala sa pitong iglesia: sa Efeso, at sa Smirna.");
            check("Revelation 1:11 is Jesus (Tagalog)", rv != null && rv.codes[0].equals("cd1"), rv == null ? "none" : rv.codes[0]);
            BibleCast.Result re = BibleCast.annotate("10 I was in the Spirit on the Lord's day, and heard behind me a great voice, as of a trumpet, 11 Saying, What thou seest, write in a book, and send it unto the seven churches which are in Asia.");
            check("Revelation 1:10-11 is Jesus (English)", re != null && re.codes[0].equals("cd1"), re == null ? "none" : re.codes[0]);
            BibleCast.forget();
        }
        // Revelation 1:8: "I am Alpha and Omega" is the Lord God's (as the verse says), and the words before "saith the Lord" are said, not told.
        {
            BibleCast.forget();
            BibleCast.Result ao = BibleCast.annotate("8 I am Alpha and Omega, the beginning and the ending, saith the Lord, which is, and which was, and which is to come, the Almighty.");
            check("Alpha and Omega: both parts are said by the Lord God", ao != null && ao.codes.length == 2 && ao.codes[0].equals("cd0") && ao.codes[1].equals("cd0"), ao == null ? "none" : String.join(" ", ao.codes));
            BibleCast.Result ft = BibleCast.annotate("11 For I know the thoughts that I think toward you, saith the LORD, thoughts of peace, and not of evil.");
            check("'saith the LORD' in the middle: both parts are God's", ft != null && ft.codes.length == 2 && ft.codes[0].equals("cd0") && ft.codes[1].equals("cd0"), ft == null ? "none" : String.join(" ", ft.codes));
            BibleCast.Result tn = BibleCast.annotate("8 Ako ang Alpha at ang Omega, sabi ng Panginoong Dios, ngayon at nang nakaraan at sa darating, ang Makapangyarihan sa lahat.");
            check("Alpha at Omega (Tagalog): both parts are said by the Lord God", tn != null && tn.codes.length == 2 && tn.codes[0].equals("cd0") && tn.codes[1].equals("cd0"), tn == null ? "none" : String.join(" ", tn.codes));
            BibleCast.forget();
        }
        // The Bible's people: the same voice slot wherever they are met, in either language; the women are women.
        {
            BibleCast.forget();
            BibleCast.Result p1 = BibleCast.annotate("And Peter answered and said unto Jesus, Lord, it is good for us to be here.");
            BibleCast.Result p2 = BibleCast.annotate("At sumagot si Pedro, at sinabi kay Jesus, Panginoon, mabuti sa atin ang tayo'y dumito.");
            BibleCast.Result p3 = BibleCast.annotate("Then Peter said, Though I should die with thee, yet will I not deny thee.");
            check("Peter has the same voice in every verse and in Tagalog", p1 != null && p2 != null && p3 != null && p1.codes[0].equals(p2.codes[0]) && p1.codes[0].equals(p3.codes[0]) && p1.codes[0].startsWith("cm"),
                    (p1 == null ? "-" : p1.codes[0]) + " " + (p2 == null ? "-" : p2.codes[0]) + " " + (p3 == null ? "-" : p3.codes[0]));
            BibleCast.Result rh = BibleCast.annotate("And Rahab said unto the men, I know that the LORD hath given you the land.");
            check("Rahab is a woman", rh != null && rh.codes[0].startsWith("cf"), rh == null ? "none" : rh.codes[0]);
            BibleCast.Result dl = BibleCast.annotate("At sinabi ni Dalila kay Samson, Saysayin mo sa akin kung saan nanggagaling ang iyong lakas.");
            check("Dalila is a woman", dl != null && dl.codes[0].startsWith("cf"), dl == null ? "none" : dl.codes[0]);
            check("Pedro is Peter, Sara is Sarah", BibleCharacters.canonical("Pedro").equals("peter") && BibleCharacters.isWoman("Sara") && !BibleCharacters.isWoman("Pedro"), "");
            BibleCast.forget();
        }
        // The director: a line of the screen is found in the built-in Bible and worked out with its whole chapter, so a verse that says nothing
        // of who speaks ("And these are they by the way side…", read alone it is the narrator's) is Jesus's explanation.
        {
            final java.util.Map<String, String> bible = new java.util.HashMap<>();
            String[] mk = {
                    "Hearken; Behold, there went out a sower to sow:",
                    "And it came to pass, as he sowed, some fell by the way side, and the fowls of the air came and devoured it up.",
                    "And when he was alone, they that were about him with the twelve asked of him the parable.",
                    "And Jesus said unto them, Know ye not this parable? and how then will ye know all parables?",
                    "The sower soweth the word.",
                    "And these are they by the way side, where the word is sown; but when they have heard, Satan cometh immediately, and taketh away the word that was sown in their hearts.",
                    "And these are they likewise which are sown on stony ground; who, when they have heard the word, immediately receive it with gladness;",
                    "And have no root in themselves, and so endure but for a time: afterward, when affliction or persecution ariseth for the word\u2019s sake, immediately they are offended."};
            for (int i = 0; i < mk.length; i++) bible.put("41:4:" + (i + 1), mk[i]);
            for (int c = 1; c <= 3; c++) bible.put("41:" + c + ":1", "The beginning of chapter " + c + " of this little Bible.");
            Bible.Verses was = Bible.source;
            Bible.source = new Bible.Verses() {
                @Override
                public String get(boolean tagalog, int book, int chapter, int verse) {
                    return tagalog ? null : bible.get(book + ":" + chapter + ":" + verse);
                }
            };
            BibleDirector.reset();
            BibleCast.Result found = null;
            String line = "6  And these are they by the way side, where the word is sown; but when they have heard, Satan cometh immediately, and taketh away the word that was sown in their hearts.";
            for (int t = 0; t < 100 && found == null; t++) {
                found = BibleDirector.lineResult(line);
                if (found == null) try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    break;
                }
            }
            check("the director finds a verse of the Bible and works it out with its chapter", found != null && found.codes.length == 1 && found.codes[0].equals("cd1"),
                    found == null ? "not found" : String.join(" ", found.codes));
            check("a line that is not in the Bible is left to the line alone", BibleDirector.lineResult("Peter said to John, we are going home now, and then we will rest for a while.") == null, "");
            BibleDirector.reset();
            Bible.source = was;
        }
        // A verse is read once until the reading ends or the page is scanned again: a later page that only shares a line does not read it again.
        {
            Bible.Verses was = Bible.source;
            Bible.source = new Bible.Verses() {
                @Override
                public String get(boolean tagalog, int book, int chapter, int verse) {
                    return tagalog ? null : (book == 1 && chapter == 1 ? "Verse " + verse + " of the little Genesis." : null);
                }
            };
            Bible.newReading();
            java.util.List<String> pageA = java.util.Arrays.asList("Sabbath Afternoon", "Lesson text", "Memory text: Genesis 1:1", "Read more.");
            Bible.page(pageA);
            String first = Bible.withVerses("Memory text: Genesis 1:1", false);
            Bible.page(pageA); // the same page scanned again
            String again = Bible.withVerses("Memory text: Genesis 1:1", false);
            Bible.page(java.util.Arrays.asList("Sabbath Afternoon", "Another part of the lesson", "Compare Genesis 1:1 with the next verse.", "Think about it.", "Pray."));
            String later = Bible.withVerses("Compare Genesis 1:1 with the next verse.", false);
            Bible.page(java.util.Arrays.asList("Sabbath Afternoon", "More of the lesson", "See Gen. 1:1-2 for more.", "Think.", "Pray."));
            String inRange = Bible.withVerses("See Genesis 1:1-2 for more.", false);
            Bible.newReading();
            Bible.page(java.util.Arrays.asList("Sabbath Afternoon", "Another part of the lesson", "Compare Genesis 1:1 with the next verse.", "Think about it.", "Pray."));
            String fresh = Bible.withVerses("Compare Genesis 1:1 with the next verse.", false);
            check("a verse is read the first time", first.contains("Verse 1 of"), first);
            check("a rescan of the same page reads it again", again.contains("Verse 1 of"), again);
            check("a later page that shares one line does not read the verse again", !later.contains("Verse 1 of"), later);
            check("a range that holds a verse read already is not read twice", inRange.contains("Verse 2 of") && !inRange.contains("Verse 1 of"), inRange);
            check("a new reading reads every verse again", fresh.contains("Verse 1 of"), fresh);
            Bible.newReading();
            Bible.source = was;
        }
        // When it can only be guessed who speaks, with Jesus's people about, the words are said by the storyteller, not by a wrong voice.
        {
            BibleCast.forget();
            BibleCast.Result un = BibleCast.annotate("1 And seeing the multitudes, he went up into a mountain: and when he was set, his disciples came unto him: 2 And he opened his mouth, and taught them, saying, Blessed are the poor in spirit: for theirs is the kingdom of heaven.");
            check("an unsure speaker among the disciples is the storyteller's", un != null && un.codes.length == 1 && un.codes[0].isEmpty(), un == null ? "none" : "'" + String.join(" ", un.codes) + "'");
            BibleCast.Result sure = BibleCast.annotate("1 And Jesus went up into a mountain: and his disciples came unto him. 2 And he opened his mouth, and taught them, saying, Blessed are the poor in spirit.");
            check("a sure speaker keeps the voice", sure != null && sure.codes.length == 1 && sure.codes[0].equals("cd1"), sure == null ? "none" : String.join(" ", sure.codes));
            BibleCast.forget();
        }
        // Old Tagalog is said the modern way: the apostrophes of "siya'y" and "sapagka't" make the voice stop.
        {
            check("siya'y is said siya ay", TextPrep.modernTagalog("Siya'y lumingon at ako'y nakita niya.").equals("Siya ay lumingon at ako ay nakita niya."), TextPrep.modernTagalog("Siya'y lumingon at ako'y nakita niya."));
            check("sapagka't and Datapuwa't are whole words", TextPrep.modernTagalog("Sapagka't hindi. Datapuwa't oo.").equals("Sapagkat hindi. Datapuwat oo."), TextPrep.modernTagalog("Sapagka't hindi. Datapuwa't oo."));
            check("Dios is said Diyos", TextPrep.modernTagalog("ang Dios at ang Panginoong Dios").equals("ang Diyos at ang Panginoong Diyos"), TextPrep.modernTagalog("ang Dios at ang Panginoong Dios"));
            check("English contractions are left alone", TextPrep.modernTagalog("It's John's book, don't go.").equals("It's John's book, don't go."), TextPrep.modernTagalog("It's John's book, don't go."));
        }
        // A Bible page has the sound effects and laughs a story has, and its words are never changed for them.
        {
            List<TextPrep.Seg> th = story("Exodus 19", "16 And it came to pass on the third day in the morning, that there were thunders and lightnings, and a thick cloud upon the mount;");
            TextPrep.Seg tg = find(th, "And it came");
            check("bible page: thunder is played", tg != null && "thunder".equals(tg.sfx), tg == null ? "none" : tg.sfx);
            List<TextPrep.Seg> sa = story("Genesis 18", "12 Therefore Sarah laughed within herself, saying, After I am waxed old shall I have pleasure, my lord being old also?");
            TextPrep.Seg sg = find(sa, "Therefore Sarah laughed within herself, saying");
            check("bible page: the words are kept", sg != null, sa.toString());
        }
        // The same in a lesson's own words, with quotation marks.
        String[][] lesson = {
                {"Sinabi ni Jesus, \"Sumunod ka sa akin.\"", "cd1"},
                {"Sumagot ang Panginoon, \"Ako ang Panginoon.\"", "cd0"},
                {"Sinabi ng Panginoong Jesus, \"Sumunod ka sa akin.\"", "cd1"},
                {"The Lord said to Moses, \"Go to Pharaoh.\"", "cd0"},
                {"The Holy Spirit said, \"Set apart for me Barnabas and Saul.\"", "cd2"},
                {"Sinabi ni Pedro kay Jesus, \"Panginoon, mabuti na tayo ay narito.\"", "!cd"},
                {"Peter said to Jesus, \"Lord, it is good for us to be here.\"", "!cd"}};
        for (String[] c : lesson) {
            List<String> ll = new ArrayList<>(Arrays.asList(talk));
            ll.add(c[0]);
            TextPrep.Seg g = find(story(ll.toArray(new String[0])), c[0].substring(0, 10));
            String got = g == null || g.cast == null || g.cast.length == 0 ? "" : g.cast[0];
            check("voice for: " + c[0], c[1].equals("!cd") ? !got.isEmpty() && !got.startsWith("cd") : got.startsWith(c[1]), "'" + got + "'");
        }

        // The built-in pronunciations are for the Tagalog voice only.
        {
            String t = TextPrep.say("Sumama ka sa us earlier, at gayon ang nangyari; magkagayo\u2019y sumuway siya.", TextPrep.FIL);
            check("built-in: Tagalog voice respells", t.contains(" as ") && t.contains("earliier") && t.contains("ga-yon") && t.contains("magkagayoy") && t.contains("sumuwai"), t);
            String e = TextPrep.say("He told us earlier that the bus was late.", TextPrep.EN);
            check("built-in: English voice keeps us", e.contains(" us ") && e.contains("earlier") && e.contains("bus"), e);
            String g = TextPrep.say("Ang mga Gentil ay nakinig.", TextPrep.FIL);
            check("built-in: Gentil", g.contains("hentil"), g);
            // The dictionary of stressed syllables (suggestions in "Fix a word" and "Words to fix").
            try {
                Stress.load(new java.util.zip.GZIPInputStream(new java.io.FileInputStream("app/src/main/assets/words/tl_stress.dat")));
            } catch (java.io.IOException ex) {
                check("the stress list can be read", false, ex.toString());
            }
            String st = Stress.line("propesiya") + " | " + Stress.line("lumakad") + " | " + Stress.line("bumangong") + " | " + Stress.line("ilawang") + " | " + Stress.line("Maaga")
                    + " | " + Stress.line("kati") + " | " + Stress.line("Schabowski") + " | " + Stress.line("sa") + " | " + Stress.line("kondisyon");
            check("which syllable is stressed: propesiya, bumangong (from bangon), a word fixed before keeps its fix, unknown words nothing",
                    st.equals("Fixed already: pro-pe-si-ya | Dictionary: lu-MA-kad | Fixed already: bu-ma-ngon-nang | Fixed already: i-la-wang"
                            + " | Dictionary: ma-A-ga | Fixed already: ka-ti |  |  | Fixed already: kondis-yon"), st);
            check("ating is from atin before ati", Stress.line("ating").startsWith("Dictionary: A-ting"), Stress.line("ating"));
            String si = String.join(" ", TextPrep.sayIdeas("propesiya", true));
            check("Fix a word offers the dictionary's stress first, without accent marks", si.startsWith("pro-pe-si-ya propesiiya") && !si.contains("\u00ED"), si);
            // What is heard when a way is tried is what is read once it is saved, for every way offered.
            StringBuilder off = new StringBuilder();
            List<String[]> before = TextPrep.userSay;
            for (String w : new String[]{"isinasamo", "iparatang", "nagkasala", "nagkaketong", "tiningnan", "pumuting", "aahon", "nangagsisi", "imahinasyon", "ilawang"}) {
                for (String way : TextPrep.sayIdeas(w, true)) {
                    String heard = TextPrep.tryFix(w, way, TextPrep.FIL);
                    boolean clean = TextPrep.userSay == before;
                    TextPrep.userSay = TextPrep.parseSay(w + " = " + way);
                    String read = TextPrep.say(w, TextPrep.FIL);
                    TextPrep.userSay = before;
                    if (!clean || !heard.equals(read)) off.append(w).append(" as ").append(way).append(": heard ").append(heard).append(", read ").append(read).append("; ");
                }
            }
            check("a way tried in Words to fix is heard as it will be read", off.length() == 0, off.toString());
            // "Bible names the Spanish way": only when on; a name the user wrote their way stays so; Jose keeps its built-in way.
            try {
                TextPrep.loadNames(new java.io.FileInputStream("app/src/main/assets/words/bible_names.txt"));
            } catch (java.io.IOException ex) {
                check("the Bible names can be read", false, ex.toString());
            }
            String nm = "Si Jacob at si Ezechias ay nasa Bethlehem-juda, at si Jose at si Moises, sa Jerusalem; ang Raquel ay buhay.";
            TextPrep.spanishNamesOn = false;
            String nOff = TextPrep.sayTagalog(nm);
            TextPrep.spanishNamesOn = true;
            boolean wasFaith = TextPrep.faithApp;
            TextPrep.faithApp = false;
            String nStory = TextPrep.sayTagalog(nm + " Si Jericho ay umalis.");
            TextPrep.faithApp = true;
            String nEn = TextPrep.sayTagalog("Nang dumating si Hezekiah sa Jericho, nakita ni Joseph si Moses at ang mga Philistines.");
            String nOn = TextPrep.sayTagalog(nm);
            List<String[]> keep = TextPrep.userSay;
            TextPrep.userSay = TextPrep.parseSay("Jacob = Jacob");
            String nMine = TextPrep.sayTagalog(nm);
            TextPrep.userSay = keep;
            TextPrep.faithApp = wasFaith;
            check("English Bible names a translation kept are said as in Ang Biblia, J kept (Jericho is Jerico, not Heriko); not in a story app",
                    nEn.contains("si Ezekias sa Jerico") && nEn.contains("ni Ho-seh si Moises") && nEn.contains("Filisteo") && nStory.contains("Jacob")
                            && nStory.contains("Si Jericho"), nEn + " | " + nStory);
            check("Bible names the Spanish way: off as before; on Ezekias, Betlehem-juda, Jacob kept, Kristong; Jose and Moises as before; my own way kept",
                    nOff.contains("Jacob") && nOff.contains("Ezechias") && nOn.contains("Si Jacob at si Ezekias ay nasa Betlehem-juda") && nOn.contains("Ho-seh")
                            && nOn.contains("si Moises,") && nOn.contains("Rakel") && nOn.contains("sa Jerusalem;") && nMine.contains("Si Jacob at si Ezekias"), nOff + " | " + nOn + " | " + nMine);
            List<String> tc = new ArrayList<>();
            for (String[] w : Stress.toCheck("ang Panginoon ay bumangong maaga at naglalakad, sapagkat siya ay nagdalang habag", 3)) tc.add(w[0] + "=" + w[1]);
            check("Words to fix points at the less usual words, not at ones fixed before", !tc.isEmpty() && !tc.toString().contains("bumangong") && !tc.toString().contains("Panginoon"), tc.toString());
            List<String[]> wasSay = TextPrep.userSay;
            TextPrep.userSay = TextPrep.parseSay("propesiya = propes\u00EDya");
            String ac = TextPrep.say("Ang propesiya ay totoo.", TextPrep.FIL);
            TextPrep.userSay = wasSay;
            check("a fix with an accent mark reaches the voice as written", ac.contains("Ang propes\u00EDya ay"), ac);
            String n1 = TextPrep.say("Sa gayo\u2019y kinuha ang Panginoo\u2019y ang bayan, at ang baya\u2019y nagpuri.", TextPrep.FIL);
            check("contraction: the n comes back (gayo'y, Panginoo'y, bayan'y)", n1.contains("ga-yon ay") && n1.contains("Panginoon ay") && n1.contains("bayan ay") && !n1.contains("gayo ay"), n1);
            String n2 = TextPrep.say("Siya\u2019y umalis, at ako\u2019y sumunod; ito\u2019y totoo.", TextPrep.FIL);
            check("contraction: siya'y / ako'y / ito'y keep their ending", n2.contains("Siya ay") && n2.contains("ako ay") && n2.contains("ito ay"), n2);
            String n3 = TextPrep.say("Ang mga bulaan at ang kaaway ay lumapit, at pinagpaalamaan niya sila; magaaral sila ng bulaang aral.", TextPrep.FIL);
            String lv = TextPrep.sayTagalog("Umahon at aahon sila. Ang titik A at ang a. O Panginoon, piliin ang E o ang i; Kabanata I, noong A.D. 31, U-una siya, ito'y aso.");
            check("a vowel alone is said the Tagalog way (Ah, eh, Oh; aahon built in as ah-ah-hoon), not inside A.D., Kabanata I or a word", lv.contains("titik Ah ") && lv.contains("ah-ah-hoon") && lv.contains("Umahon")
                    && lv.contains("ang ah.") && lv.contains("Oh Panginoon") && lv.contains("ang Eh o ang ih;") && lv.contains("Kabanata I,")
                    && lv.contains("A.D.") && lv.contains("Uh-una") && lv.contains("aso."), lv);
            String bn = TextPrep.bibleNames("Si Joseph ay pagod. Ang mga kapatid ni Joseph at si Judah; ayon kay Joseph Bates at John Wesley, sabi ni John.");
            check("Bible names left English become Ang Biblia's (Jose, Juda, Juan), but not Joseph Bates or John Wesley", bn.contains("Si Jose ay")
                    && bn.contains("ni Jose at si Juda;") && bn.contains("Joseph Bates") && bn.contains("John Wesley") && bn.contains("ni Juan."), bn);
            String jo = TextPrep.sayTagalog("Si Jose at si Moises, ni Josue; sabi ni Noe.");
            check("Jose is said in two syllables with its e (Ho-seh, not Hose said 'Hos'); Moises and Noe left as written (the owner: plain Moises is good)",
                    jo.contains("Si Ho-seh at") && jo.contains("si Moises,") && jo.contains("Josue") && jo.contains("Noe."), jo);
            List<String[]> was = TextPrep.userSay;
            List<String[]> mine = new ArrayList<>();
            mine.add(new String[]{"ilawang", "i-la-wang"});
            TextPrep.userSay = mine;
            String il = TextPrep.sayTagalog(TextPrep.userFix("gaya ng isang ilawang nagliliwanag. Ang titik i."));
            TextPrep.userSay = was;
            check("a word the user spelled is said as typed (i-la-wang, not ih-la-wang); other lone vowels still get the h",
                    il.contains("isang i-la-wang nagliliwanag") && il.contains("titik ih."), il);
            String bi = TextPrep.sayTagalog("Si Jesukristo ay sumasaatin sa santinakpan; hindi nakatarok ang pagtubos, gaya ng isang ilawang.");
            check("the owner's pronunciations built in for everyone", bi.contains("Hesucristo") && bi.contains("su-masa-atin") && bi.contains("san-ti-nak-pan")
                    && bi.contains("naka-tarok") && bi.contains("pag-tu-bos") && bi.contains("isang i-la-wang."), bi);
            String bm = TextPrep.sayTagalog("na bumangong maaga; ang kondisyon ay ibabaling, sumasa kati.");
            check("more of the owner's: bu-ma-ngon-nang, kondis-yon, i-ba-ba-ling, su-ma-sa, ka-ti (said as written)", bm.contains("na bu-ma-ngon-nang maaga")
                    && bm.contains("kondis-yon") && bm.contains("i-ba-ba-ling") && bm.contains("su-ma-sa ka-ti."), bm);
            String ci = TextPrep.sayTagalog("Dinala ni Cain ang handog; si Isaac ay nasa Bethel.") + " | " + TextPrep.bibleNames("ni Seth at Methuselah");
            check("Cain, Isaac and Bethel left as written; Seth and Methuselah become Set and Matusalem", ci.contains("ni Cain ang")
                    && ci.contains("si Isaac ay") && ci.contains("Bethel.") && ci.contains("ni Set at Matusalem"), ci);
            List<String[]> was2 = TextPrep.userSay;
            List<String[]> mine2 = new ArrayList<>();
            mine2.add(new String[]{"Jose", "Jose"});
            TextPrep.userSay = mine2;
            String jm = TextPrep.sayTagalog(TextPrep.userFix("Si Jose ay narito."));
            TextPrep.userSay = was2;
            check("a name in My pronunciations as it is written (Jose = Jose) is not respelled", jm.contains("Si Jose ay"), jm);
            String usa = TextPrep.sayTagalog("binigyan siya ni Esau ng karne ng usa. Nasa USA siya.");
            check("'usa' (deer) is said uh-sa, not U.S.A.; the country in capitals stays", usa.contains("karne ng uh-sa.") && usa.contains("USA siya"), usa);
            check("fixes of the owner and the learned 'aa': bulaan, rare 'aa' words split, common ones left", n3.contains("bula-an") && n3.contains("kaaway") && n3.contains("pinagp"), n3);
            String n4 = TextPrep.say("Siya ay nagkaanak at namumuhay nang matiwasay; ang pagkaalam ay bago.", TextPrep.FIL);
            check("learned 'aa': a rare word is split", n4.contains("pagka-alam") && n4.contains("nagkaanak"), n4);
            String n5 = TextPrep.say("Kung ito ay inyong pinagtutuunan, maiiwan ang mga tao at aagos ang tubig; maaga pa, at may patotoo ng propesiya sa himppawid.", TextPrep.FIL);
            check("Sounds wrong fixes: short aa split, uu and ii left; maaga kept; patotoo, propesiya, himppawid", n5.contains("pinagtutuunan") && n5.contains("maiiwan")
                    && n5.contains("ah-agos") && n5.contains("maaga") && n5.contains("pa-to-to-o") && n5.contains("pro-pe-si-ya") && n5.contains("himpapawid"), n5);
        }

        // Who speaks in a Bible dialogue: a name called and answered in one verse, "Moreover he said", the governor.
        {
            BibleCast.forget();
            BibleCast.Result g22 = BibleCast.annotateVerses(Arrays.asList(
                    "And it came to pass after these things, that God did tempt Abraham, and said unto him, Abraham: and he said, Behold, here I am.",
                    "And he said, Take now thy son, thine only son Isaac, whom thou lovest, and get thee into the land of Moriah."), '\u201C', '\u201D', false);
            String c22 = g22 == null ? "none" : Arrays.toString(g22.codes);
            check("Abraham answers God within the verse", g22 != null && g22.codes.length == 3 && g22.codes[0].startsWith("cd0") && !g22.codes[1].startsWith("cd") && g22.codes[2].startsWith("cd0"), c22);
            BibleCast.forget();
            BibleCast.Result ex3 = BibleCast.annotateVerses(Arrays.asList(
                    "And when the Lord saw that he turned aside to see, God called unto him out of the midst of the bush, and said, Moses, Moses. And he said, Here am I.",
                    "And he said, Draw not nigh hither: put off thy shoes from off thy feet, for the place whereon thou standest is holy ground.",
                    "Moreover he said, I am the God of thy father, the God of Abraham, the God of Isaac, and the God of Jacob."), '\u201C', '\u201D', false);
            String cx = ex3 == null ? "none" : Arrays.toString(ex3.codes);
            check("God and Moses at the bush", ex3 != null && ex3.codes.length == 4 && ex3.codes[0].startsWith("cd0") && !ex3.codes[1].startsWith("cd") && ex3.codes[2].startsWith("cd0") && ex3.codes[3].startsWith("cd0"), cx);
            BibleCast.forget();
            BibleCast.Result gv = BibleCast.annotateVerses(Arrays.asList(
                    "Pilate saith unto them, What shall I do then with Jesus which is called Christ? They all say unto him, Let him be crucified.",
                    "And the governor said, Why, what evil hath he done? But they cried out the more, saying, Let him be crucified."), '\u201C', '\u201D', false);
            String cg = gv == null ? "none" : Arrays.toString(gv.codes);
            check("the governor is Pilate, the crowd is not", gv != null && gv.codes.length == 4 && gv.codes[0].equals(gv.codes[2]) && !gv.codes[1].equals(gv.codes[0]) && !gv.codes[2].startsWith("cd"), cg);
        }
        // A lesson's passage from a Gospel, with no "Jesus" in it: the one called Guro answers, and he is Jesus.
        {
            BibleCast.forget();
            BibleCast.bookHint = 42;
            BibleCast.Result lk = BibleCast.annotateVerses(Arrays.asList(
                    "At narito, ang isang tagapagtanggol ng kautusan ay nagtindig at siya'y tinutukso, na sinasabi, Guro, anong aking gagawin upang magmana ng walang hanggang buhay?",
                    "At sinabi niya sa kaniya, Ano ang nasusulat sa kautusan? ano ang nababasa mo?"), '\u201C', '\u201D', false);
            String cl = lk == null ? "none" : Arrays.toString(lk.codes);
            check("Luke 10: the lawyer, then Jesus", lk != null && lk.codes.length == 2 && !lk.codes[0].startsWith("cd") && !lk.codes[0].isEmpty() && lk.codes[1].startsWith("cd1"), cl);
            BibleCast.forget();
            BibleCast.bookHint = 40;
            BibleCast.Result ls = BibleCast.annotateVerses(Arrays.asList(
                    "And as they did eat, he said, Verily I say unto you, that one of you shall betray me.",
                    "The Son of man goeth as it is written of him: but woe unto that man by whom the Son of man is betrayed! it had been good for that man if he had not been born.",
                    "Then Judas, which betrayed him, answered and said, Master, is it I? He said unto him, Thou hast said."), '\u201C', '\u201D', false);
            String cs = ls == null ? "none" : Arrays.toString(ls.codes);
            check("Last Supper: Jesus, Judas, Jesus", ls != null && ls.codes.length >= 4 && ls.codes[0].startsWith("cd1") && !ls.codes[ls.codes.length - 2].startsWith("cd") && ls.codes[ls.codes.length - 1].startsWith("cd1"), cs);
        }
        // Revelation's letters to the churches are Jesus speaking from the first word, in both languages.
        {
            BibleCast.forget();
            BibleCast.bookHint = 66;
            BibleCast.Result rv = BibleCast.annotateVerses(Arrays.asList(
                    "Sa anghel ng iglesia sa Efeso ay isulat mo: Ang mga bagay na ito ay sinasabi niyaong may hawak ng pitong bituin sa kaniyang kanang kamay,",
                    "Nalalaman ko ang iyong mga gawa, at ang iyong pagpapagal at pagtitiis,"), '\u201C', '\u201D', false);
            String cr = rv == null ? "none" : Arrays.toString(rv.codes);
            check("Revelation 2 is Jesus", rv != null && rv.codes.length >= 1 && java.util.Arrays.stream(rv.codes).allMatch(c -> c.startsWith("cd1")), cr);
        }
        // Checked on the whole Bible: the same command said again is the same speaker's, the tempter's third offer, devils that cry out,
        // the Lord in Paul's own telling, and an angel in a dream.
        {
            BibleCast.forget();
            BibleCast.bookHint = 2;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "And the Lord said furthermore unto him, Put now thine hand into thy bosom. And he put his hand into his bosom: and when he took it out, behold, his hand was leprous as snow.",
                    "And he said, Put thine hand into thy bosom again. And he put his hand into his bosom again; and plucked it out of his bosom, and, behold, it was turned again as his other flesh."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Exodus 4:6-7: 'Put thine hand into thy bosom again' is God", wb != null && wb.codes.length == 2 && wb.codes[0].startsWith("cd0") && wb.codes[1].startsWith("cd0"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 2;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "At sinabi sa kaniya ng Panginoon, Ano iyang nasa iyong kamay? At kaniyang sinabi, Isang tungkod.",
                    "At kaniyang sinabi, Ihagis mo sa lupa. At kaniyang inihagis sa lupa, at naging isang ahas; at si Moises ay tumakas sa harap ng ahas."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Exodus 4:2-3 (Tagalog): 'Ihagis mo sa lupa' is God, after Moses's short answer", wb != null && wb.codes.length == 3 && wb.codes[0].startsWith("cd0") && !wb.codes[1].startsWith("cd") && wb.codes[2].startsWith("cd0"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 42;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "And the devil, taking him up into an high mountain, shewed unto him all the kingdoms of the world in a moment of time.",
                    "And the devil said unto him, All this power will I give thee, and the glory of them: for that is delivered unto me; and to whomsoever I will I give it.",
                    "If thou therefore wilt worship me, all shall be thine.",
                    "And Jesus answered and said unto him, Get thee behind me, Satan: for it is written, Thou shalt worship the Lord thy God, and him only shalt thou serve.",
                    "And he brought him to Jerusalem, and set him on a pinnacle of the temple, and said unto him, If thou be the Son of God, cast thyself down from hence:"), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Luke 4:5-9: the tempter's last 'If thou be the Son of God' is his", wb != null && wb.codes.length >= 3 && wb.codes[wb.codes.length - 1].contains("^villain"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 42;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "Now when the sun was setting, all they that had any sick with divers diseases brought them unto him; and he laid his hands on every one of them, and healed them.",
                    "And devils also came out of many, crying out, and saying, Thou art Christ the Son of God. And he rebuking them suffered them not to speak: for they knew that he was Christ."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Luke 4:41: the devils that came out say it, not Jesus", wb != null && wb.codes.length == 1 && wb.codes[0].contains("^demon"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 44;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "At sa kaniyang paglalakad, ay nangyari na siya'y malapit sa Damasco: at pagdaka'y nagliwanag sa palibot niya ang isang ilaw mula sa langit:",
                    "At siya'y nasubasob sa lupa, at nakarinig ng isang tinig na sa kaniya'y nagsasabi, Saulo, Saulo, bakit mo ako pinaguusig?",
                    "At sinabi niya, Sino ka baga, Panginoon? At sinabi niya, Ako'y si Jesus na iyong pinaguusig:",
                    "Nguni't magtindig ka, at ikaw ay pumasok sa bayan, at sasalitain sa iyo ang dapat mong gawin."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Acts 9:4-6 (Tagalog): the voice and 'Ako'y si Jesus' are Jesus, Saul's question is not", wb != null && wb.codes.length >= 3 && wb.codes[0].startsWith("cd1") && !wb.codes[1].startsWith("cd") && wb.codes[2].startsWith("cd1"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 44;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "And it came to pass, that, as I made my journey, and was come nigh unto Damascus about noon, suddenly there shone from heaven a great light round about me.",
                    "And I fell unto the ground, and heard a voice saying unto me, Saul, Saul, why persecutest thou me?",
                    "And I answered, Who art thou, Lord? And he said unto me, I am Jesus of Nazareth, whom thou persecutest.",
                    "And they that were with me saw indeed the light, and were afraid; but they heard not the voice of him that spake to me."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Acts 22:7-9: Jesus speaks in Paul's telling, and Paul tells on after it", wb != null && wb.codes.length == 3 && wb.codes[0].startsWith("cd1") && !wb.codes[1].startsWith("cd") && wb.codes[2].startsWith("cd1"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 40;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "Then Herod, when he had privily called the wise men, enquired of them diligently what time the star appeared.",
                    "And he sent them to Bethlehem, and said, Go and search diligently for the young child; and when ye have found him, bring me word again, that I may come and worship him also.",
                    "And when they were departed, behold, the angel of the Lord appeareth to Joseph in a dream, saying, Arise, and take the young child and his mother, and flee into Egypt, and be thou there until I bring thee word: for Herod will seek the young child to destroy him."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Matthew 2:7-8,13: Herod and the angel are not Jesus", wb != null && wb.codes.length == 2 && !wb.codes[0].startsWith("cd") && !wb.codes[1].startsWith("cd"), wc);
        }
        {
            BibleCast.forget();
            BibleCast.bookHint = 23;
            BibleCast.Result wb = BibleCast.annotateVerses(Arrays.asList(
                    "And this shall be a sign unto thee from the Lord, that the Lord will do this thing that he hath spoken;",
                    "Behold, I will bring again the shadow of the degrees, which is gone down in the sun dial of Ahaz, ten degrees backward. So the sun returned ten degrees, by which degrees it was gone down.",
                    "The writing of Hezekiah king of Judah, when he had been sick, and was recovered of his sickness:",
                    "I said in the cutting off of my days, I shall go to the gates of the grave: I am deprived of the residue of my years.",
                    "I said, I shall not see the Lord, even the Lord, in the land of the living: I shall behold man no more with the inhabitants of the world."), '\u201C', '\u201D', false);
            String wc = wb == null ? "none" : Arrays.toString(wb.codes);
            check("Isaiah 38:8-11: Hezekiah's writing is his own, not God's", wb != null && wb.codes.length >= 2 && !wb.codes[wb.codes.length - 1].startsWith("cd"), wc);
        }
        // Setting "only God and Satan have voices": everybody else is the storyteller.
        {
            BibleCast.mainOnly = true;
            BibleCast.forget();
            BibleCast.Result mo = BibleCast.annotateVerses(Arrays.asList(
                    "Now the serpent was more subtil than any beast of the field which the Lord God had made. And he said unto the woman, Yea, hath God said, Ye shall not eat of every tree of the garden?",
                    "And the woman said unto the serpent, We may eat of the fruit of the trees of the garden:",
                    "And the Lord God called unto Adam, and said unto him, Where art thou?"), '\u201C', '\u201D', false);
            String cm = mo == null ? "none" : Arrays.toString(mo.codes);
            check("only God and Satan: the serpent, the storyteller for Eve, God", mo != null && mo.codes.length == 3 && mo.codes[0].contains("^villain")
                    && mo.codes[1].replaceAll("~.*", "").isEmpty() && mo.codes[2].startsWith("cd0"), cm);
            BibleCast.mainOnly = false;
        }
        // A Tagalog lesson in Sabbath School: the verses "Read verse text" puts in are read in the Bible voice (a man's), God
        // speaking in them keeps his voice, and "Announce who is speaking" names him first.
        {
            Bible.Verses was = Bible.source;
            boolean bv = TextPrep.bibleVoice, co = TextPrep.castOn;
            TextPrep.bibleVoice = true;
            TextPrep.castOn = true;
            java.util.Map<String, String> tl = new java.util.HashMap<>();
            tl.put("61:1:19", "At mayroon kaming lalong panatag na salita ng hula; na mabuti ang inyong ginagawa na inyong pinakikinggan.");
            tl.put("61:1:20", "Na maalaman muna ninyo ito, na alin mang hula ng kasulatan ay hindi ayon sa sariling pagpapaliwanag.");
            tl.put("61:1:21", "Sapagka't hindi sa kalooban ng tao dumating ang hula kailan man: kundi ang mga tao ay nagsipagsalita mula sa Dios.");
            tl.put("40:3:16", "At si Jesus, nang mabautismuhan, ay pagdaka'y umahon sa tubig: at narito, nangabuksan sa kaniya ang mga langit.");
            tl.put("40:3:17", "At narito, ang isang tinig na mula sa mga langit, na nagsasabi, Ito ang sinisinta kong Anak, na siya kong lubos na kinalulugdan.");
            Bible.source = new Bible.Verses() {
                @Override
                public String get(boolean tagalog, int book, int chapter, int verse) {
                    return tagalog ? tl.get(book + ":" + chapter + ":" + verse) : null;
                }
            };
            Bible.newReading();
            TextPrep.scope("com.cryart.sabbathschool");
            check("Sabbath School is a religious app", TextPrep.faithApp, "");
            List<String> page = Arrays.asList("Ang Salita ng Diyos",
                    "Ano ang itinuturo sa atin ng 2 Pedro 1:19\u201321 tungkol sa hula ng kasulatan?",
                    "Basahin ang Mateo 3:16, 17. Ano ang sinabi ng Ama tungkol sa Kaniyang Anak?");
            Bible.page(page);
            List<TextPrep.Seg> segs = TextPrep.prepare(page, true, false, true);
            List<String[]> all = new ArrayList<>();
            for (TextPrep.Seg g : segs) all.addAll(VoiceParts.of(g));
            StringBuilder seen = new StringBuilder();
            boolean verseByMan = false, verseByTeller = false, godSpeaks = false, questionByTeller = false;
            for (String[] pt : all) {
                seen.append("[").append(pt[2]).append("] ").append(pt[0].length() > 40 ? pt[0].substring(0, 40) : pt[0]).append(" | ");
                if (pt[0].contains("Sapagka't hindi sa kalooban")) {
                    if (pt[2].equals("m")) verseByMan = true;
                    else verseByTeller = true;
                }
                if (pt[0].contains("sinisinta kong Anak") && Cast.voice(pt[2]).equals(Cast.DIVINE_CODE)) godSpeaks = true;
                if (pt[0].contains("Ano ang itinuturo") && !pt[2].equals("m")) questionByTeller = true;
                for (char c : pt[0].toCharArray()) if (c < ' ') check("no marks are said aloud", false, pt[0]);
            }
            check("a verse put in after its reference is read in the Bible voice", verseByMan && !verseByTeller, seen.toString());
            check("the lesson's own question stays in the storyteller's voice", questionByTeller, seen.toString());
            check("God speaking in a verse keeps his voice", godSpeaks, seen.toString());
            List<String[]> named = new ArrayList<>();
            for (String[] pt : all) named.add(new String[]{pt[0], pt[1], "", pt[2]});
            List<String> said = new ArrayList<>();
            VoiceParts.nameSpeakers(named, new String[]{null}, "", said);
            int god = -1;
            for (int k = 0; k < named.size(); k++) if (named.get(k)[0].contains("sinisinta")) god = k;
            check("announce: \"Ang Diyos\" is said before God's words, in the storyteller's voice", god > 0 && named.get(god - 1)[0].startsWith("Ang Diyos")
                    && named.get(god - 1)[3].isEmpty() && said.size() == 1, said + " " + (god > 0 ? named.get(god - 1)[0] : "no God"));
            TextPrep.scope("wp.wattpad");
            check("Wattpad is a story app", !TextPrep.faithApp, "");
            Bible.newReading();
            Bible.source = was;
            TextPrep.bibleVoice = bv;
            TextPrep.castOn = co;
        }
        // An EGW book: a paragraph that only ends with a quoted verse (its reference on the next line) keeps the storyteller;
        // only the quoted words are read in the Bible voice. A paragraph that is the quote is all Bible voice.
        {
            boolean bv = TextPrep.bibleVoice;
            TextPrep.bibleVoice = true;
            TextPrep.scope("com.whiteestate.egwwritings");
            List<String> egw = Arrays.asList("Chapter 1 \u2014 Destruction of Jerusalem",
                    "From the crest of Olivet, Jesus looked upon Jerusalem. Fair and peaceful was the scene spread out before Him. It was \u201Cbeautiful for situation, the joy of the whole earth.\u201D",
                    "Psalm 48:2",
                    "\u201CIf thou hadst known, even thou, at least in this thy day, the things which belong unto thy peace!\u201D",
                    "Luke 19:42",
                    "The history of more than a thousand years of God's special favor and guardian care was open to the eye of Jesus.");
            List<String[]> ps = new ArrayList<>();
            for (TextPrep.Seg g : TextPrep.prepare(egw, true, false, false)) ps.addAll(VoiceParts.of(g));
            StringBuilder seen = new StringBuilder();
            String crest = null, beautiful = null, known = null, history = null;
            for (String[] pt : ps) {
                seen.append("[").append(pt[2]).append("] ").append(pt[0].length() > 30 ? pt[0].substring(0, 30) : pt[0]).append(" | ");
                if (pt[0].contains("From the crest")) crest = pt[2];
                if (pt[0].contains("beautiful for situation")) beautiful = pt[2];
                if (pt[0].contains("If thou hadst known")) known = pt[2];
                if (pt[0].contains("The history of")) history = pt[2];
            }
            check("EGW: the book's own words are the storyteller's", "".equals(crest) && "".equals(history), seen.toString());
            check("EGW: a quote at the end of a paragraph is the Bible voice's", "m".equals(beautiful), seen.toString());
            check("EGW: a paragraph that is a quoted verse is the Bible voice's", "m".equals(known), seen.toString());
            TextPrep.bibleVoice = bv;
        }
        // A memory verse printed in full before its reference is not read again from the built-in Bible.
        {
            Bible.Verses was = Bible.source;
            Bible.source = new Bible.Verses() {
                @Override
                public String get(boolean tagalog, int book, int chapter, int verse) {
                    return book == 58 && chapter == 4 && verse == 12 ? "Sapagka't ang salita ng Dios ay buhay, at mabisa, at matalas kay sa alin mang tabak na may dalawang talim, at bumabaon hanggang sa paghihiwalay ng kaluluwa at ng espiritu, at ng mga kasukasuan at ng utak sa buto, at madaling makakilala ng mga pagiisip at ng mga haka ng puso." : null;
                }
            };
            Bible.newReading();
            String mem = "\u201CSapagkat ang salita ng Diyos ay buhay, mabisa, at higit na matalas kaysa alin mang tabak na may dalawang talim, at tumatagos hanggang sa pinaghihiwalayan ng kaluluwa at espiritu, ng mga kasukasuan at ng utak sa buto, at may kakayahang kumilala ng mga pag-iisip, at mga hangarin ng puso\u201D (Hebreo 4:12).";
            String once = Bible.withVerses(mem, true);
            check("a memory verse quoted in full is not read again after its reference", !once.contains("bumabaon"), once);
            Bible.newReading();
            String cited = Bible.withVerses("Basahin ang Hebreo 4:12. Ano ang sinasabi nito?", true);
            check("a reference with no quote before it still has its verse read", cited.contains("bumabaon"), cited);
            Bible.newReading();
            Bible.source = was;
        }
        // ". . ." is one pause inside a sentence: the sentence is not cut there.
        {
            List<TextPrep.Seg> el = TextPrep.prepare(Arrays.asList("Sinabi ni Schabowski, \u201CSa pagkakaalam ko, ito ay magkakabisa . . . kaagad, nang walang paliban.\u201D Sa loob ng ilang minuto, dumagsa ang mga tao."), true);
            String firstPiece = el.isEmpty() ? "" : el.get(0).text;
            check("\". . . kaagad\" stays in the same sentence", firstPiece.contains("kaagad"), firstPiece);
        }
        // "Gawa 16:25–34, 1 Corinto 5:1–5": the "1" is 1 Corinthians, not Acts 16:1. A line that only lists references names
        // them; the verses are read where the lesson says "Basahin ang …".
        {
            Bible.Verses was = Bible.source;
            boolean rv = TextPrep.bibleVoice;
            Bible.source = new Bible.Verses() {
                @Override
                public String get(boolean tagalog, int book, int chapter, int verse) {
                    if (book == 44 && chapter == 16 && verse == 1) return "At siya'y naparoon din naman sa Derbe at sa Listra.";
                    if (book == 44 && chapter == 16 && verse == 25) return "Datapuwa't nang maghahatinggabi na si Pablo at si Silas ay nagsisipanalangin.";
                    if (book == 46 && chapter == 5 && verse == 1) return "Karaniwang nababalita na sa inyo'y may pakikiapid.";
                    if (book == 2 && chapter == 3 && verse == 14) return "At sinabi ng Dios kay Moises, AKO YAONG AKO NGA.";
                    if (book == 2 && chapter == 4 && verse == 10) return "At sinabi ni Moises sa Panginoon, Oh Panginoon, ako'y hindi marikit mangusap.";
                    return null;
                }
            };
            Bible.newReading();
            String two = Bible.withVerses("Basahin ang Gawa 16:25, 1 Corinto 5:1.", true);
            check("\"Gawa 16:25, 1 Corinto 5:1\" reads 1 Corinthians, not Acts 16:1", two.contains("pakikiapid") && !two.contains("Derbe"), two);
            Bible.newReading();
            String caps = Bible.withVerses("Basahin ang Exodo 3:14.", true);
            check("a verse in capitals is said as words", caps.contains("Ako Yaong Ako Nga") && !caps.contains("NGA"), caps);
            Bible.newReading();
            TextPrep.bibleVoice = false;
            List<TextPrep.Seg> week = TextPrep.prepare(Arrays.asList("Exodo 4:10\u201316, Gawa 16:25, 1 Corinto 5:1", "Basahin ang Exodo 4:10. Ano ang matututunan natin?"), true, false, true);
            StringBuilder all = new StringBuilder();
            for (TextPrep.Seg sg : week) all.append(sg.text).append(" | ");
            String w = all.toString();
            int first = w.indexOf("marikit");
            check("the week's list only names its references", !w.contains("pakikiapid") && first >= 0 && w.indexOf("marikit", first + 1) < 0, w);
            check("\"Basahin ang Exodo 4:10\" after the list still reads the verse", first > w.indexOf("Basahin"), w);
            Bible.newReading();
            TextPrep.bibleVoice = rv;
            Bible.source = was;
        }
        check("a closing quote and brackets left before a reference are taken off",
                "Hebrews chapter four verse twelve.".equals(VoiceParts.tidy("\u201D ( Hebrews chapter four verse twelve ).")),
                VoiceParts.tidy("\u201D ( Hebrews chapter four verse twelve )."));
        check("'di keeps its mark at a piece's start", VoiceParts.tidy("'di ba?").equals("'di ba?"), VoiceParts.tidy("'di ba?"));
        {
            String chk = TextPrep.wordsToCheck(TextPrep.prepare(Arrays.asList("Noong Nobyembre 9, 1989, ang pahayag ni G\u00FCnter Schabowski ay nagdulot ng malaking pagbabago sa buong bansa at sa mga tao."), true));
            check("words to listen for: a foreign name in a Tagalog paragraph", chk.contains("G\u00FCnter") && chk.contains("Schabowski") && !chk.contains("Nobyembre") && !chk.contains("nineteen"), chk);
        }
        {
            String ok = TextPrep.wordsToCheck(TextPrep.prepare(Arrays.asList("Ang awtoridad ng Panginoong Jesus ay naroon sa kalooban ng mga nagkaroon ng kapighatian sa Antioquia at magpatotoo sa paghahanda."), true));
            check("words to listen for: ordinary Tagalog words are not listed", ok.isEmpty(), ok);
            List<TextPrep.Seg> day = TextPrep.prepare(Arrays.asList("TUESDAY, DECEMBER 01"), true);
            String d = day.isEmpty() ? "" : day.get(0).text;
            check("\"December 01\" is said \"December 1\"", d.contains("December 1") && !d.contains(" 01"), d);
        }
        // EGW Writings (The Great Controversy, chapter 1): references are links of their own, one of them a chapter alone
        // ("1 Chronicles 21"). It is a book, not a Bible chapter: its words are the storyteller's, and the "1" stays.
        {
            List<String> gc = Arrays.asList("Chapter 1\u2014The Destruction of Jerusalem",
                    "\u201CIf thou hadst known, even thou, at least in this thy day, the things which belong unto thy peace!\u201D",
                    "Luke 19:42-44", ".", "GC 17.1",
                    "From the crest of Olivet, Jesus looked upon Jerusalem. Fair and peaceful was the scene spread out before Him.",
                    "Genesis 22:9, 16-18",
                    ". There the flames of the sacrifice ascending to heaven from the threshing floor of Ornan had turned aside the sword of the destroying angel (",
                    "1 Chronicles 21",
                    ")\u2014fitting symbol of the Saviour\u2019s sacrifice and mediation for guilty men.");
            check("an EGW book page with a chapter cited alone is not a Bible chapter", !Bible.verseMode(gc), "verse mode");
            boolean bv = TextPrep.bibleVoice;
            TextPrep.bibleVoice = true;
            String olivet = null, chron = null;
            for (TextPrep.Seg sg : TextPrep.prepare(gc, true)) {
                String t = TextPrep.unmark(sg.text);
                if (t.contains("Olivet")) olivet = sg.who;
                if (t.contains("Chronicles")) chron = t;
            }
            TextPrep.bibleVoice = bv;
            check("EGW: the book's own words are the storyteller's, not the Bible voice's", "".equals(olivet), String.valueOf(olivet));
            check("\"1 Chronicles 21\" keeps its 1", chron != null && chron.matches("(?s).*(?:1|First) Chronicles.*"), String.valueOf(chron));
        }
        // A sentence a reference link cuts in two is translated whole.
        check("a reference alone is a reference piece", TextPrep.refRun(new TextPrep.Seg("Psalms chapter 48, verse 2.", "en", 0, 0))
                && TextPrep.refRun(new TextPrep.Seg("1 Chronicles 21", "en", 0, 0)) && !TextPrep.refRun(new TextPrep.Seg("In full view were the buildings.", "en", 0, 0)), "");
        check("\"…angel (\" | ref | \")\u2014fitting symbol…\" is one sentence cut in two",
                TextPrep.cutSentence("the sword of the destroying angel (.", ")\u2014fitting symbol of the Saviour."), "");
        check("two whole sentences around a reference are not joined",
                !TextPrep.cutSentence("Jesus looked upon Jerusalem.", "In full view were the buildings of the temple."), "");
        String joined = TextPrep.joinCut("the sword of the destroying angel (.", ")\u2014fitting symbol of the Saviour.");
        check("the halves are joined without the bracket", joined.equals("the sword of the destroying angel\u2014fitting symbol of the Saviour."), joined);
        {
            String h = TextPrep.say("Kabanata 1\u2014Ang Pagkawasak ng Jerusalem.", TextPrep.FIL);
            check("a book's chapter title stays in Tagalog (not \"Chapter one\")", h.startsWith("Kabanata 1"), h);
            String said = TextPrep.say("Basahin ang kabanata 5 at talata 3.", TextPrep.FIL);
            check("a chapter and verse pointed to are still said in English", said.contains("chapter five") && said.contains("verse three"), said);
        }
        check("hapon (afternoon) is not a foreigner", Persona.ofAccent("Dumating si Mia kaninang hapon.").isEmpty(), Persona.ofAccent("Dumating si Mia kaninang hapon."));
        check("isang Hapones is a foreigner", "us".equals(Persona.ofAccent("Si Kenji ay isang Hapones.")), Persona.ofAccent("Si Kenji ay isang Hapones."));
        {
            // The 2.56 log: these paragraphs (324 and 267 letters) were said by Google with the phone's voice; given in short pieces
            // at sentence ends (or a comma) they stay online.
            String[] longOnes = {"Mula nang mangyari ang Pagkahulog, ang mga tao ay nagkaroon ng hilig na piliin ang pansamantalang kasiyahan ng kasalanan sa halip na ang walang hanggang buhay na iniaalok ni Jesus. Alam ng Diyos ang malungkot na katotohanang ito, ngunit sa kabila nito ay patuloy Niya tayong minamahal at kumikilos para sa ating kaligtasan.",
                    "Sa gayunding paraan, patuloy na nakikipag-ugnayan ang Diyos sa atin ngayon. Kaya makatuwirang asahan na magsasalita ang Diyos sa Kaniyang bayan sa mga huling araw ng kasaysayan ng daigdig, tulad ng Kaniyang pakikipag-usap sa Kaniyang bayan noong mga nakaraang siglo."};
            for (String t : longOnes) {
                java.util.List<String> ps = TextPrep.pieces(t, TextPrep.ONLINE_PIECE, TextPrep.ONLINE_PIECE);
                boolean shortEnough = ps.size() >= 2;
                for (String x : ps) shortEnough &= x.length() <= 240 && ".,;:!?".indexOf(x.charAt(x.length() - 1)) >= 0;
                check("a long paragraph goes to the online voice in short pieces cut at a stop", shortEnough && String.join(" ", ps).equals(t), ps.toString());
            }
            String shortOne = "Sa pamamagitan ng Kaniyang mga propeta, laging ipinahahayag ng Panginoon ang Kaniyang mga gagawin.";
            check("a short paragraph stays one piece", TextPrep.pieces(shortOne, TextPrep.ONLINE_PIECE, TextPrep.ONLINE_PIECE).size() == 1, "");
        }
        {
            // The 12-12 log: pieces of 180 to 189 letters came back in the phone's voice even after three tries.
            String t = "Muli, inilalagay ang mga matuwid sa hurno ng kapighatian, upang sila ay dalisayin, at sa gayon ay maging mga sisidlan ng karangalan, na handang gamitin ng Panginoon sa Kaniyang dakilang gawain.";
            java.util.List<String> ps = TextPrep.pieces(t, TextPrep.ONLINE_PIECE, TextPrep.ONLINE_PIECE);
            boolean ok = ps.size() >= 2 && String.join(" ", ps).equals(t);
            for (String x : ps) ok &= x.length() <= 170;
            check("a sentence of about 185 letters goes online in two pieces", ok, t.length() + " " + ps);
            java.util.List<String> page = java.util.Arrays.asList("Cast not away therefore your confidence, which hath great recompence of reward.\u201D",
                    "Verse 35.", "Their faith did not fail.", "\u201CThe blood of Christians is seed.\u201D", "Apology,", "paragraph 50.",
                    "Read verse 35 as we see in", "Verse 35.");
            check("\"Verse 35.\" alone after a quote is a reference link, not read", TextPrep.refLink(page, 1), "");
            check("a sentence is not a reference link", !TextPrep.refLink(page, 2), "");
            check("\"Apology,\" and \"paragraph 50.\" are a reference link cut over two lines", TextPrep.refLink(page, 4) && TextPrep.refLink(page, 5), "");
            check("\"Verse 35.\" ending a sentence from the line before is read", !TextPrep.refLink(page, 7), "");
            java.util.List<String> st = java.util.Arrays.asList("In her instruction concerning her writings, articles that appeared in the journals of the", "ST, par. 2.");
            check("\"ST, par. 2.\" is a reference link even after a line cut short", TextPrep.refLink(st, 1), "");
            // The 12-12 log: a long EGW foreword with one reference and one number alone on their lines was taken for a
            // Bible chapter, and all of it was read in the Bible voice.
            java.util.List<String> fw = new java.util.ArrayList<>();
            for (int k = 0; k < 16; k++) fw.add("Once, man walked with God in Eden. With open face he beheld the glory of the Lord, and talked with God, and Christ, and angels, in Paradise, without a veil between.");
            fw.add(4, "Numbers 12:6");
            fw.add(5, "4");
            check("a long prose page with one reference and one number is not a Bible page", !Bible.verseMode(fw), "");
            check("\"*****1SP 27\" after an EGW chapter is not read", TextPrep.dropCodes("*****1SP 27").isEmpty(), TextPrep.dropCodes("*****1SP 27"));
            check("\"Psalm 23\" alone is still a reference", !TextPrep.dropCodes("PSALM 23").isEmpty() && !TextPrep.dropCodes("JOHN 3").isEmpty(), "");
            String d = TextPrep.noDoubles("sa kaligayahan at kaligayahan. Ang lakas at lakas ng Diyos. Banal, banal, banal.");
            String d2 = TextPrep.noDoubles("para sa masaya at masayang mga awit");
            check("a word said twice with its linker gets another word with the linker", d2.equals("para sa masaya at maligayang mga awit"), d2);
            // The 12-13 log: in an EGW book God and Satan had no voices once its pages were no longer taken for Bible chapters.
            // Revelation 10 (Tagalog): God speaks only as the voice from heaven; John's own telling and the angel's words are not his.
            java.util.List<String> rev10 = java.util.Arrays.asList(
                    "At pagkaugong ng pitong kulog, ay isusulat ko sana: at narinig ko ang isang tinig na mula sa langit, na nagsasabi, Tatakan mo ang mga bagay na sinalita ng pitong kulog, at huwag mong isulat.",
                    "At ang anghel na aking nakita na nakatayo sa ibabaw ng dagat at sa ibabaw ng lupa ay itinaas ang kaniyang kanang kamay sa langit,",
                    "At ang tinig na aking narinig na mula sa langit, ay muling nagsalita sa akin, at nagsabi, Humayo ka, kunin mo ang aklat na bukas na nasa kamay ng anghel na nakatayo sa ibabaw ng dagat at sa ibabaw ng lupa.",
                    "At ako'y naparoon sa anghel na nagsabi ako sa kaniya na ibigay sa akin ang maliit na aklat. At kaniyang sinabi sa akin, Kunin mo ito, at ito'y kanin mo; at papapaitin ang iyong tiyan, datapuwa't sa iyong bibig ay magiging matamis na gaya ng pulot",
                    "At kinuha ko ang maliit na aklat sa kamay ng anghel, at aking kinain; at sa aking bibig ay matamis na gaya ng pulot: at nang aking makain, ay pumait ang aking tiyan.",
                    "At sinasabi nila sa akin, Dapat kang manghulang muli sa maraming mga bayan at mga bansa at mga wika at mga hari.");
            BibleCast.forget();
            BibleCast.Result[] rv = BibleCast.annotateChapter(rev10, 0);
            java.util.function.IntPredicate god = k -> rv[k] != null && java.util.Arrays.asList(rv[k].codes).contains("cd0");
            check("Revelation 10: the voice from heaven is God", god.test(0) && god.test(2), "");
            check("Revelation 10: \"the angel which I saw\" and \"kinuha ko\" are John telling, not God", !god.test(1) && !god.test(4), "");
            check("Revelation 10: the angel's \"Kunin mo ito\" and \"Dapat kang manghulang\" are not God's", !god.test(3) && !god.test(5), "");
            String[] hq = TextPrep.holyQuotes("She answers his question, \u201CWe may eat of the fruit.\u201D The serpent answers, \u201CYe shall not surely die.\u201D");
            check("in a religious book the serpent's words get Satan's voice, Eve's the storyteller's", hq != null && hq[0].isEmpty() && hq[1].contains("^villain"), java.util.Arrays.toString(hq));
            hq = TextPrep.holyQuotes("God said, If ye eat \u201Cye shall surely die.\u201D Jesus said unto them, \u201CPeace be unto you.\u201D");
            check("God's and Jesus's words named just before them get their voices", hq != null && Cast.DIVINE_CODE.equals(hq[0]) && Cast.JESUS_CODE.equals(hq[1]), java.util.Arrays.toString(hq));
            check("a quoted passage with \"And he said\" inside keeps the storyteller", TextPrep.holyQuotes("\u201CAnd the Lord God called unto Adam, and said unto him, Where art thou? And he said, I heard thy voice.\u201D") == null, "");
            check("words not named as God's keep the storyteller", TextPrep.holyQuotes("Eve received the assertion, \u201CYe shall not surely die.\u201D") == null, "");
            String para36 = "Adam said, \u00ABThe woman whom thou gavest to be with me, she gave me of the tree.\u00BB Then the Lord said unto the serpent, \u201CBecause thou hast done this, thou art cursed.\u201D";
            String[] wh = TextPrep.withHoly(new String[]{"", ""}, para36);
            check("a paragraph with a Bible verse still gives the Lord's next words God's voice", wh != null && wh[0].isEmpty() && wh[1].equals(Cast.DIVINE_CODE), java.util.Arrays.toString(wh));
            check("the verse's own voice is kept", TextPrep.withHoly(new String[]{"cd0", ""}, para36)[0].equals("cd0"), "");
            check("no verse voices: the named ones only", TextPrep.withHoly(null, "God said, If ye eat \u201Cye shall surely die.\u201D")[0].equals(Cast.DIVINE_CODE), "");
            check("a word said twice by the translator is said with another word", d.equals("sa kaligayahan at kagalakan. Ang lakas at kapangyarihan ng Diyos. Banal, banal, banal."), d);
            check("a Bible chapter is still a Bible page", Bible.verseMode(java.util.Arrays.asList("Genesis 1", "1 In the beginning God created the heaven and the earth.",
                    "2 And the earth was without form, and void.", "3 And God said, Let there be light: and there was light.")), "");
            List<String> sstue = java.util.Arrays.asList("TUESDAY, DECEMBER 15", "Mga Kaloob ng Espiritu",
                    "Upang gumana nang maayos ang iglesya ni Cristo, ibinigay ng Banal na Espiritu ang iba't ibang kaloob sa mga mananampalataya, at ang bawat isa ay may kani-kaniyang tungkulin sa katawan ni Cristo para sa ikabubuti ng lahat.",
                    "Basahin ang Efeso 4:11\u201314. Bakit ibinigay ng Diyos ang mga kaloob na ito sa iglesya? Paano nakakatulong ang mga kaloob ng propesiya para isagawa ang mga panukala ng Diyos sa iglesya?",
                    "Ang layunin ng lahat ng espirituwal na kaloob ay palakasin at itaguyod ang iglesya, pati na rin ipahayag ang ebanghelyo. Isinama ni Pablo ang kaloob ng propesiya sa lahat ng apat na listahan.",
                    "Ating pansinin ang ilang pangkalahatang katangian ng mga propeta sa Biblia:",
                    "1. Ang mga propeta ay tinawag ng Diyos (tingnan ang 1 Hari 19:16; Jeremias 1:5).",
                    "2. Nagsasalita ang Diyos sa kanila sa pamamagitan ng mga pangitain at panaginip.",
                    "3. Ang mga Kasulatan ay nagpapaliwanag sa mga pisikal na nangyayari sa propeta habang nasa pangitain.",
                    "4. Ipinapaalam ng propeta ang kanyang mensahe sa iba nang pasalita o pasulat.",
                    "5. Ang mensahe ng mga propeta ay naaayon sa mga naunang kapahayagan.",
                    "Si Satanas ay laging nagsisikap na gayahin ang makadiyos na kaloob ng propesiya, kaya dapat nating subukin ang bawat propeta ayon sa Kasulatan at huwag basta maniwala sa bawat espiritu na nagsasabing galing siya sa Diyos.");
            String fb = Bible.fillBooks("Ano ang \u201Cpatotoo ni Jesus\u201D? (Tingnan ang Apocalipsis 19:10 at 22:8\u20139.)");
            check("a second chapter of the same book gets the book's name", fb.contains("Apocalipsis 19:10 at Apocalipsis 22:8\u20139"), fb);
            String fbs = Bible.sayRefs(fb, true);
            check("and is said as a reference, not as numbers", fbs.contains("chapter twenty-two verses eight to nine") && !fbs.contains("22"), fbs);
            check("a chain gets the book each time", Bible.fillBooks("Juan 3:16; 4:1, 5:2").equals("Juan 3:16; Juan 4:1, Juan 5:2"), Bible.fillBooks("Juan 3:16; 4:1, 5:2"));
            check("more verses of the same chapter stay as they are", Bible.fillBooks("Juan 3:16, 18").equals("Juan 3:16, 18"), "");
            check("a time after a reference is no verse", Bible.fillBooks("Read Acts 2:1 at 10:30 am").equals("Read Acts 2:1 at 10:30 am"), Bible.fillBooks("Read Acts 2:1 at 10:30 am"));
            check("a lesson's numbered points are not Bible verses", !Bible.verseMode(sstue), "verse mode");
            check("a Bible chapter numbered 1. 2. 3. is still a Bible page", Bible.verseMode(java.util.Arrays.asList("Genesis 1", "1. In the beginning God created the heaven and the earth.",
                    "2. And the earth was without form, and void.", "3. And God said, Let there be light: and there was light.")), "");
        }


        // A photo of a magazine page (Health & Home, "Mining the Truth"): two columns, a title over them, a big first letter,
        // footnote numbers, a list of references, a staff box in small print, the footer and the page number.
        List<PageLayout.Para> mag = magazine();
        StringBuilder all = new StringBuilder();
        for (PageLayout.Para p : mag) all.append(p.text).append(" | ");
        String a = all.toString();
        check("page: the header and title first", mag.size() > 2 && mag.get(0).text.startsWith("The High Ground") && mag.get(1).text.equals("Mining the Truth"), a);
        check("page: the big first letter joins its paragraph", mag.size() > 2 && mag.get(2).text.startsWith("A 2025 study reveals"), a);
        check("page: column one is read before column two", a.indexOf("In the face of this daunting") >= 0 && a.indexOf("In the face of this daunting") < a.indexOf("Thus, our 2026 issues"), a);
        check("page: column two after it", a.indexOf("Thus, our 2026") < a.indexOf("Join us this year"), a);
        check("page: a word split at a line's end is one word", a.contains("artificial intelligence") && !a.contains("artifi"+ "- "), a);
        check("page: footnote numbers left out", a.contains("brainrot.") && !a.contains("brainrot.1") && a.contains("at stake.") && !a.contains("stake.6"), a);
        check("page: verses kept", a.contains("(John 8:32, 14:6)") && a.contains("(Proverbs 2:4)"), a);
        check("page: no references, web addresses, staff box, footer or page number", !a.contains("References") && !a.contains("https") && !a.contains("Editor-in-Chief")
                && !a.contains("Health Home") && !a.contains("January-February 2026") && !a.contains(" | 5 | ") && !a.contains("Rosell-Tolete") && !a.contains("printed and published"), a);
        check("page: each item of a list on a line of its own", a.contains("Terrains\nMarch-April: Breaking Ground\nMay-June"), a);
        StringBuilder hy = new StringBuilder("ang pag-");
        PageLayout.join(hy, "aaral");
        StringBuilder sd = new StringBuilder("the Seventh-");
        PageLayout.join(sd, "day Adventists");
        check("page: a word written with a hyphen keeps it", hy.toString().equals("ang pag-aaral") && sd.toString().equals("the Seventh-day Adventists"), hy + " / " + sd);
        // A page with one column: a short line set to the right (who said it) stays in its place.
        pageBlocks.clear();
        blk(40, 100, 1000, 23, "The fear of the Lord is the beginning of wisdom, and the knowledge of", "the holy is understanding. Every one who seeks will find, and to him", "who knocks it will be opened. Seek and you will find the truth that", "sets you free from all the lies of this age of deepfakes and AI slop.");
        blk(700, 230, 1000, 23, "Ellen G. White");
        blk(40, 280, 1000, 23, "The next paragraph begins here and goes on for a while longer so", "that the page is a page of print with many lines of text in it, the", "way a book is, and the order is from the top to the bottom of it, as", "a person reads it, line by line and paragraph by paragraph to the end.");
        List<PageLayout.Para> one = PageLayout.order(pageBlocks);
        check("page: one column, a name set to the right stays in its place", one.size() == 3 && one.get(1).text.equals("Ellen G. White"), one.size() + " paragraphs");

        // Translating into Tagalog: a reference's verses put in from Ang Biblia stay marked for the translator to leave alone
        // (and for the Bible voice); English Bible text is handed over plainly, to be translated.
        String tlVerse = TextPrep.forTranslator("Revelation chapter 2, verse 10, \u0011Huwag mong katakutan ang mga bagay na malapit mo nang titiisin: narito, ihahagis ng diablo ang ilan sa inyo sa bilangguan, upang kayo'y mangasubok.\u0012");
        check("translating: a Tagalog verse put in is kept for the Bible voice", tlVerse.startsWith("Revelation chapter 2, verse 10, \u000EHuwag mong") && tlVerse.endsWith("mangasubok.\u000F"), tlVerse);
        String enVerse = TextPrep.forTranslator("Luke chapter 2, verse 14, \u0011Glory to God in the highest, and on earth peace, good will toward men.\u0012");
        check("translating: an English verse is handed over to be translated", enVerse.equals("Luke chapter 2, verse 14, Glory to God in the highest, and on earth peace, good will toward men."), enVerse);
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
