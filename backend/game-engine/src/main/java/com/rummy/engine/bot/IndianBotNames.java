package com.rummy.engine.bot;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pool of curated men-only Indian display names and gamer handles for AI seats.
 * Bots should look like regular players — never use "Bot" / "AI" labels or female names.
 */
public final class IndianBotNames {

    private static final String[] RAW_NAMES = {
            "Kevin Varghese", "Satyajit Kar", "Shashwat Badal", "Gaurish Bhakta", "Chakradev Viswanathan", "Sohail Ramakrishnan",
            "Samar Cherian", "Samaksh Panchal", "Farhan Thaker", "Karthik Gaba", "Jairaj Natarajan", "Arjun Pradhan",
            "Robert Chaudhuri", "Azaan Saran", "Frederick Master", "Tejas Kakar", "Zehaan Oberoi", "Zayyan Wason",
            "Kedar Dewan", "Armaan Bhardwaj", "Sandeep Parmar", "Nachiket Srivastava", "Wridesh Sandhu", "Sayan Aggarwal",
            "Debojit Dubey", "Nirav Badami", "Ryan Sabharwal", "Debasish Krishna", "Oliver Jain", "Isaac Raval",
            "Ekbal Sekhon", "Shailesh Ganesh", "Yug Bose", "Vikram Dutta", "Sudhanshu Rau", "Advik Naik",
            "Imran Barman", "Ashwin Hora", "Zubeen Dalal", "Chaitanya Saraf", "Shantanu Deo", "Veer Rao",
            "Pranit Mangal", "Simon Basak", "Anurag Swaminathan", "Siddhant Mitra", "Omkar Shah", "Atharva Goyal",
            "Zayan Gandhi", "Sagnik Dhar", "Jaimin Ram", "Shaurya Bali", "Vinay Arora", "Vaibhav Mital",
            "Gautam Shukla", "Vasanth Balakrishnan", "Jackson Dar", "Parth Keer", "Sanjay Patil", "Girik Vig",
            "Rwitobroto Madan", "Jayesh Bansal", "Nitesh Brahmbhatt", "Wyatt Desai", "Shlok Rajan", "Thomas Mukherjee",
            "Karan Baria", "Dipankar Apte", "Tirth Dutt", "Pratap Hans", "Faizan Chhabra", "Pratyush Thakur",
            "Nakul Gupta", "Gopal Dhingra", "Prosenjit Malhotra", "Vikash Hayre", "Jeremiah Handa", "Diganta Lalla",
            "Rishit Misra", "Nithin Rathi", "Anirban Gala", "Hemang Dhillon", "Pranesh Manne", "Prathamesh Sagar",
            "Inderjit Sahni", "Udant Vohra", "Luke Batra", "Raghav Kothari", "Rupesh Taneja", "Subrat Bakshi",
            "Rakesh Bedi", "Moksh Oommen", "Anupam Boase", "Indrajit Gour", "Ajoy Nadig", "Shreyas Sethi",
            "Maanav Talwar", "Ravinder Bath", "Tarak Krish", "Rohan Bail", "Akshay Guha", "Laksh Biswas",
            "Aarnav Chatterjee", "Koushik Nath", "Bharath Shenoy", "Manbir Grewal", "Hrishikesh Dube", "Fariq Sama",
            "Chetan Arya", "Joydeep Dugar", "Amol Sami", "Keshav Soni", "Tushit Bhavsar", "Kaushik Patel",
            "Ikbal Narain", "Irfan Khare", "Advay Chokshi", "Lalit Deshmukh", "Devarsh Parmer", "Aayush Bal",
            "Dakshesh Nagi", "Sathvik Solanki", "Krishna Ravi", "Niranjan Balan", "Vedant Chandran", "Kiaan Dugal",
            "Rehan Anne", "Nishant Mander", "Bhaben Prabhakar", "Unni Behl", "Amey Prashad", "Ekaraj Sastry",
            "Uday Rege", "Aadil Wagle", "Darsh Karnik", "Bappaditya Wable", "Manthan Seth", "Satyam Nazareth",
            "Ronav Ramanathan", "Jack Dass", "Devansh Sangha", "Manraj Saini", "Tarun Bumb", "Praneel Mohan",
            "Atharv Chopra", "Avinash Mahajan", "Tanmay Menon", "Jagdish Bains", "Pritesh Sharma", "Ranveer Deshpande",
            "Kairav Garg", "Abeer Sarma", "Dalbir Atwal", "Onkar Raju", "Manish Sheth", "Dev Dani",
            "Mayank Pal", "Lakshit Balay", "Joshua Singh", "Avanish Varughese", "Hemant Lanka", "Girish Char",
            "Noah Shetty", "Naksh Choudhury", "Adarsh Borde", "Gaurav Tara", "Kabir Brar", "Sarthak Purohit",
            "Yash Aurora", "Bhavin Kalita", "Arnav Korpal", "Dhrubajyoti Seshadri", "Chandru Chanda", "Krunal Bassi",
            "Azad Tak", "Kanwar Chakrabarti", "Ekansh Doctor", "Gagan Bahl", "Aaqib Wadhwa", "Biswajit Toor",
            "Jagat Nori", "Zaid Chaudry", "Atul Modi", "Nilesh Kata", "George Dua", "Himmat Nagar",
            "Shailendra Pandey", "Veerendra Morar", "Roshan Bhat", "Neel Bhatt", "Pawan", "Fateh",
            "Mitesh", "Pranav", "Oscar", "Madhav", "Eklavya", "Manvendra",
            "Kalpit", "Abhinandan", "Bhupendra", "Rajesh", "Sujoy", "Umesh",
            "Viren", "Kanishk", "Agastya", "Subhajit", "Sparsh", "Akhil",
            "Udit", "Xavier", "Debashish", "Faraj", "Rishi", "Faras",
            "Madhavan", "Dhanush", "Yatan", "Milind", "Anshuman", "Aamir",
            "Prasun", "Aravind", "Shahid", "Chandan", "Vihaan", "Shubham",
            "Jonathan", "Danish", "Ishaan", "Patrick", "Dhananjay", "Advaith",
            "Faris", "Anirudh", "Viraj", "Shouvik", "Bhanwar", "Rushil",
            "Shankar", "Finn", "Abir", "Vincent", "Ranjeet", "Mohammed",
            "Victor", "Niladri", "Peter", "Kaushal", "Gunbir", "Liam",
            "Lokendra", "Ojas", "Soham", "Chinmay", "Rutvik", "Hredhaan",
            "Akhilesh", "Aryan", "Daniel", "Kavan", "Qabil", "Samuel",
            "Theodore", "Arnab", "Utkarsh", "Abhimanyu", "Ishwar", "Shivansh",
            "Govind", "Shivam", "Chakradhar", "Yashwant", "Sudhir", "William",
            "Balendra", "Gokul", "Jayant", "Saravanan", "Tanish", "Rayaan",
            "Tanmoy", "Dipak", "Vijay", "Pradeep", "Andrew", "Pankaj",
            "Tejpal", "Abdul", "Kshitij", "Mahendra", "Nadeem", "Akash",
            "Sameer", "Vishnu", "Chandran", "Alexander", "Henry", "Harit",
            "Jaiveer", "Jacob", "Aniruddha", "Hiren", "Rayyan", "Ronith",
            "Parag", "Ujjwal", "Nathaniel", "Naitik", "Balraj", "Girindra",
            "Nicholas", "Alok", "Lakhinandan", "Indranil", "Meet", "Ayushman",
            "Hritik", "Dhruv", "Vatsal", "Jatin", "Gaurang", "Saksham",
            "Teerth", "Prabir", "Junaid", "Tanay", "Ashutosh", "Mihir",
            "Yashwanth", "Adwait", "Prabhat", "Keshab", "Lakshay", "Rituraj",
            "Digvijay", "Maanas", "Jagdeep", "Jash", "Yagnesh", "Debjit",
            "Neeraj", "Rajendra", "Gajendra", "Reyansh", "Kuldeep", "Avyukt",
            "Qasim", "Aadi", "Ajay", "Mainak", "Harrison", "Saurav",
            "Gatik", "Matthew", "Kapil", "Madhusudan", "Jason", "Sriram",
            "Balveer", "Dominic", "Chintan", "Ranbir", "Dhaval", "Ajinkya",
            "Charles", "Bimal", "Bachittar", "Mandar", "Sudarshan", "Anoop",
            "Nihal", "Wriddhish", "Soumyajit", "Jeet", "Hitesh", "Christopher",
            "Harshit", "Devesh", "Darshan", "Manan", "Rachit", "Abhiram",
            "Ranjan", "Kaustubh", "Naman", "Aarav", "Ayush", "Mithilesh",
            "Upkaar", "Baljiwan", "Benjamin", "Muneeb", "Narpat", "Arindam",
            "Tavish", "Jai", "Aniket", "Dileep", "Owen", "Shashank",
            "Charan", "Bhushan", "Wazir", "Aadhavan", "Bhavesh", "Aarush",
            "Udarsh", "Wahab", "Champak", "Animesh", "Rajveer", "Vraj",
            "Rudra", "Krish", "Mukesh", "Tristan", "Isaiah", "Harish",
            "Balvan", "Omkaar", "rohan_47", "patil_108", "arjun_23", "zubair786",
            "aniket_56", "devendra77", "soumyajit_34", "karthik_205", "rahul_89", "mehta_112",
            "harshit63", "nirav_501", "vishal_44", "tanmay_98", "farhan_786", "darshan_31",
            "shubham_67", "ranbir_105", "akshay_29", "sourav_88", "praveen_321", "yuvraj_54",
            "amit_901", "arindam_73", "siddharth_19", "bhavesh_66", "naveen_204", "shreyas_81",
            "imran_786", "vaibhav_39", "deepak_117", "rohit_69", "anurag_302", "vikas_57",
            "parth_111", "vivek_45", "kunal_208", "subham_76", "rajveer_99", "faizal_123",
            "mihir_32", "govind_71", "pratik_505", "shivam_28", "zayan_64", "amol_93",
            "keshav_107", "ranjit_42", "omkar_801", "manav_62", "ronak_77", "sudarshan_26",
            "vicky_909", "chandan_48", "aditya_215", "irfan_786", "shashank_53", "lokesh_102",
            "jatin_37", "anirudh_84", "mukesh_69", "abir_56", "harsh_303", "pritam_91",
            "kartik_125", "raghav_43", "dhruv_208", "sandeep_72", "soham_33", "rehan_87",
            "ajinkya_116", "saurabh_64", "bikash_29", "nitish_104", "shlok_55", "manish_211",
            "vishnu_78", "jayesh_36", "anand_909", "tejas_47", "roshan_123", "sameer_82",
            "gagan_304", "pratham_61", "nikhil_95", "armaan_218", "sudhir_74", "vedant_39",
            "rakesh_107", "zubair_52", "yash_801", "tanish_66", "77_rohan", "aman_452",
            "908_kunal", "lucky_321", "mihir_808", "123_sahil", "raj_506", "tiger_91",
            "62_ankit", "dev_777", "804_parth", "vicky_209", "19_akash", "rocky_501",
            "sam_88", "305_karan", "yash_606", "27_sourav", "king_410", "88_abhay",
            "nitin_909", "512_rahul", "36_darshan", "armaan_808", "701_vishal", "champ_55",
            "91_pratik", "rishi_404", "208_manish", "sid_777", "63_ajay", "hunter_19",
            "450_omkar", "neel_303", "72_keshav", "909_ronak", "max_501", "14_viraj",
            "jay_808", "321_sanjay", "babu_67", "58_mayank", "707_tej", "ansh_909",
            "26_amit", "rider_88", "601_vikram", "harsh_420", "18_rohit", "808_nihal",
            "monty_72", "47_pranav", "909_gagan", "ace_321", "33_abhishek", "705_samar",
            "11_dhruv", "505_naveen", "boss_77", "28_siddharth", "902_bikash", "raju_303",
            "64_tanmay", "777_jatin", "neo_91", "205_harsh", "39_vivek", "blaze_808",
            "710_kartik", "56_ishan", "909_sumeet", "rio_404", "23_ritesh", "601_karan",
            "pro_786", "82_aditya", "505_raghav", "rocky_212", "17_vedant", "900_chirag",
            "76_sandeep", "shadow_55", "304_govind", "49_saurabh", "808_ishwar", "66_rajat",
            "turbo_99", "202_vishnu", "51_lokesh", "909_rahim", "37_kaushal", "707_om",
            "84_deepak", "410_arjun", "69_praveen", "412_rahul", "aman_729", "x_raj_88",
            "91_siddhu", "lucky_604", "728_karan", "rohit_316", "55_monty", "its_ved_92",
            "804_nirav", "dev_619", "kunal_731", "207_aryan", "armaan_406", "63_vicky",
            "neo_729", "915_samar", "yash_284", "king_603", "72_ritvik", "ansh_419",
            "601_mihir", "rock_827", "jatin_305", "turbo_619", "918_akash", "pratham_407",
            "bhavik_625", "39_ronit", "ace_718", "devansh_204", "507_sahil", "vish_831",
            "26_rajveer", "blaze_492", "tanay_706", "813_omkar", "rishi_527", "94_keshav",
            "neo_316", "vikrant_802", "610_tej", "harsh_439", "max_728", "samar_916",
            "705_gautam", "chirag_328", "its_ron_71", "118_abhay", "lucky_839", "arnav_620",
            "47_dhruv", "siddh_503", "820_pranay", "manan_614", "99_ajinkya", "vihan_735",
            "rider_428", "306_nakul", "priyansh_817", "71_gagan", "rohan_529", "900_ishan",
            "vicky_613", "28_tushar", "shadow_740", "devraj_315", "502_nihal", "varun_826",
            "captain_419", "65_amit", "parth_907", "816_manish", "soham_624", "31_rudra",
            "rocky_508", "tanish_713", "405_abhishek", "viraj_926", "neo_514", "87_saurav",
            "raghav_630", "714_kartik", "boss_825", "52_om", "darshan_418", "903_pratik",
            "mihir_627", "24_sanket", "ace_519", "aniket_830", "612_suyash", "tejas_407",
            "76_kaushik", "818_naveen", "yash_529", "turbo_306"
    };

    private static final int BOY_AVATAR_COUNT = 15;
    private static final String[] NAMES;

    static {
        List<String> shuffled = Arrays.asList(RAW_NAMES.clone());
        Collections.shuffle(shuffled, new java.util.Random(20260317L));
        NAMES = shuffled.toArray(new String[0]);
    }

    private IndianBotNames() {
    }

    public static int size() {
        return NAMES.length;
    }

    public static List<String> all() {
        return Collections.unmodifiableList(Arrays.asList(NAMES));
    }

    /** Random name from the full pool (may collide if called many times). */
    public static String random() {
        return NAMES[ThreadLocalRandom.current().nextInt(NAMES.length)];
    }

    /**
     * Picks a deterministic male portrait avatar ID ("boy-01" .. "boy-15") for an AI seat.
     * Bots strictly use male avatars only.
     */
    public static String boyAvatarFor(String identifier) {
        String key = (identifier == null || identifier.isBlank()) ? "bot" : identifier.trim();
        int idx = Math.floorMod(key.hashCode(), BOY_AVATAR_COUNT) + 1;
        return String.format("boy-%02d", idx);
    }

    /**
     * Picks a random unused name and adds it to {@code used}.
     * Falls back to a numeric suffix only if the entire pool is exhausted.
     */
    public static String nextUnique(Set<String> used) {
        Set<String> occupied = used != null ? used : new HashSet<>();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        for (int attempt = 0; attempt < NAMES.length * 3; attempt++) {
            String candidate = NAMES[rng.nextInt(NAMES.length)];
            if (occupied.add(candidate)) {
                return candidate;
            }
        }

        for (String candidate : NAMES) {
            if (occupied.add(candidate)) {
                return candidate;
            }
        }

        String fallback = NAMES[rng.nextInt(NAMES.length)] + "_" + rng.nextInt(10, 99);
        occupied.add(fallback);
        return fallback;
    }

    public static String nextUnique(Collection<String> alreadyTaken) {
        Set<String> used = alreadyTaken == null ? new HashSet<>() : new HashSet<>(alreadyTaken);
        return nextUnique(used);
    }
}
