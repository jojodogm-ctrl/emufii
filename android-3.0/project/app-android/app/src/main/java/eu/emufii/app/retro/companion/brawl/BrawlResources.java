// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.brawl;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Original-disc art publication/provenance. DiscIO prepares output/disc first. */
public final class BrawlResources {
    private static final String DOL="569ebdeadbc315ef7fbef5b63b2aa43ef25f793e77d366010e17a8440a0a5178";
    private static final String MELEE="56c5bb3e201db6a0a91e710d583f0cbe42b98094e7b86c4009abb5d927391b40";
    private BrawlResources() {}
    private static final ThreadLocal<BooleanSupplier> CANCELLATION = new ThreadLocal<>();
    static void checkCancelled() {
        BooleanSupplier supplier=CANCELLATION.get();
        if(supplier!=null&&supplier.getAsBoolean())throw new CancellationException("Companion preparation cancelled");
    }

    public static synchronized void prepare(File output) throws Exception {
        prepare(output,()->false);
    }
    public static synchronized void prepare(File output,BooleanSupplier cancelled) throws Exception {
        BooleanSupplier previous=CANCELLATION.get();
        CANCELLATION.set(cancelled);
        try { checkCancelled(); prepareCurrent(output); checkCancelled(); }
        finally { if(previous==null)CANCELLATION.remove();else CANCELLATION.set(previous); }
    }
    private static void prepareCurrent(File output) throws Exception {
        if(BrawlArt.ready(output)&&valid(output,null)&&validReceipt(output))return;
        File disc=new File(output,"disc");
        verifyOriginal(disc);
        if(BrawlArt.ready(output)&&valid(output,disc)){
            JSONObject manifest=new JSONObject(new String(Files.readAllBytes(new File(output,"manifest.json").toPath()),StandardCharsets.UTF_8));
            writeReceipt(output,manifest.getJSONObject("generatedFiles"));BrawlArt.erase(disc);return;
        }
        String error=BrawlArt.build(disc,output);
        if(error!=null)throw new IOException(error);
        if(!BrawlArt.ready(output)||!valid(output,null)||!validReceipt(output))throw new IOException("Brawl art verification failed");
    }
    private static void verifyOriginal(File disc)throws Exception {
        byte[] boot=Files.readAllBytes(new File(disc,"sys/boot.bin").toPath());
        if(boot.length<8||!new String(boot,0,6,StandardCharsets.US_ASCII).equals("RSBE01")||boot[7]!=1||
                !hash(new File(disc,"sys/main.dol")).equals(DOL)||!hash(new File(disc,"files/module/sora_melee.rel")).equals(MELEE))
            throw new IOException("This Brawl companion needs the verified original USA revision 1 disc");
    }
    private static List<File> sources(File disc)throws IOException {
        List<File> files=new ArrayList<>();
        for(String name:new String[]{"sys/boot.bin","sys/main.dol","files/module/sora_melee.rel",
                "files/menu/common/StockFaceTex_en.brres","files/info/Info_en.brres","files/menu2/sc_title_en.pac",
                "files/system/font/font_hira.brfnt","files/system/font/font_melee.brfnt"})files.add(new File(disc,name));
        File[] portraits=new File(disc,"files/menu/common/char_bust_tex").listFiles((d,n)->n.startsWith("MenSelchrFaceB")&&n.endsWith(".brres"));
        if(portraits==null||portraits.length==0||portraits.length>128)throw new IOException("Missing Brawl portrait archives");
        Arrays.sort(portraits);files.addAll(Arrays.asList(portraits));return files;
    }
    private static void generated(File root,File dir,List<File> out)throws IOException {
        if(Files.isSymbolicLink(dir.toPath()))throw new IOException("Linked Brawl cache");
        File[] children=dir.listFiles();if(children==null)throw new IOException("Unreadable Brawl cache");
        for(File f:children){checkCancelled();if(f.isDirectory())generated(root,f,out);else if(f.getName().endsWith(".png")||f.getName().endsWith(".json"))out.add(f);}
        if(out.size()>4096)throw new IOException("Too many Brawl resources");
    }
    static void writeManifest(File disc,File stage)throws Exception {
        verifyOriginal(disc);
        JSONObject source=new JSONObject(),outputs=new JSONObject();
        for(File f:sources(disc))source.put(relative(disc,f),hash(f));
        List<File> files=new ArrayList<>();generated(stage,stage,files);
        for(File f:files)outputs.put(relative(stage,f),hash(f));
        JSONObject manifest=new JSONObject().put("schema",1).put("kind","private-brawl-retail-hud")
                .put("gameId","RSBE01").put("revision",1).put("language","en").put("mainDolSha256",DOL)
                .put("sourceFiles",source).put("generatedFiles",outputs)
                .put("builtBy","Emufii; Brawl art/font rules adapted from WiiDS c13ad40")
                .put("presentationNote","Original own-disc pixels and fonts; independent lower-screen placement. Original upper HUD remains intact.");
        Files.write(new File(stage,"manifest.json").toPath(),manifest.toString(2).getBytes(StandardCharsets.UTF_8));
        writeReceipt(stage,outputs);
    }
    private static void writeReceipt(File output,JSONObject outputs)throws Exception {
        TreeMap<String,String> hashes=new TreeMap<>();
        for(java.util.Iterator<String> keys=outputs.keys();keys.hasNext();){String name=keys.next();hashes.put(name,outputs.getString(name));}
        hashes.put("manifest.json",hash(new File(output,"manifest.json")));
        writeReceiptLines(output,hashes);
    }
    private static void writeReceiptLines(File output,Map<String,String> hashes)throws Exception {
        StringBuilder text=new StringBuilder("emufii-brawl-cache-v1 RSBE01 1 ").append(DOL).append(' ').append(MELEE).append(' ').append(hashes.size()).append('\n');
        for(Map.Entry<String,String> entry:hashes.entrySet())text.append(entry.getValue()).append(" \"").append(entry.getKey()).append("\"\n");
        File temporary=new File(output,"emufii-brawl-cache-v1.tmp"),receipt=new File(output,"emufii-brawl-cache-v1.ready");
        Files.write(temporary.toPath(),text.toString().getBytes(StandardCharsets.US_ASCII));
        checkCancelled();
        Files.move(temporary.toPath(),receipt.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
    private static boolean validReceipt(File output){
        try {
            File receipt=new File(output,"emufii-brawl-cache-v1.ready");if(!receipt.isFile()||Files.isSymbolicLink(receipt.toPath())||receipt.length()>2*1024*1024)return false;
            List<String> lines=Files.readAllLines(receipt.toPath(),StandardCharsets.US_ASCII);if(lines.isEmpty())return false;
            String[] head=lines.get(0).split(" ");if(head.length!=6||!head[0].equals("emufii-brawl-cache-v1")||!head[1].equals("RSBE01")||!head[2].equals("1")||!head[3].equals(DOL)||!head[4].equals(MELEE))return false;
            int count=Integer.parseInt(head[5]);if(count<40||count>4096||lines.size()!=count+1)return false;
            if(!lines.get(0).equals("emufii-brawl-cache-v1 RSBE01 1 "+DOL+" "+MELEE+" "+count))return false;
            HashSet<String> names=new HashSet<>();long total=0;
            for(int i=1;i<lines.size();i++){String line=lines.get(i);if(line.length()<68||line.charAt(64)!=' '||line.charAt(65)!='\"'||line.charAt(line.length()-1)!='\"')return false;
                String name=line.substring(66,line.length()-1);if(name.length()>256||name.contains("\"")||!names.add(name))return false;File file=safe(output,name);total+=file.length();if(file.length()>16*1024*1024||total>128*1024*1024||!hash(file).equals(line.substring(0,64)))return false;}
            for(String name:new String[]{"manifest.json","logo.png","bust_01_0.png","stock_01_0.png","dmg_0.png","mark_01.png","fonts/font_hira.json","fonts/font_melee.json"})if(!names.contains(name))return false;
            return true;
        }catch(CancellationException cancelled){throw cancelled;}catch(Exception invalid){return false;}
    }
    private static boolean valid(File output,File disc) {
        try {
            File manifest=new File(output,"manifest.json");if(!manifest.isFile()||manifest.length()>2*1024*1024)return false;
            JSONObject m=new JSONObject(new String(Files.readAllBytes(manifest.toPath()),StandardCharsets.UTF_8));
            if(!m.getString("gameId").equals("RSBE01")||m.getInt("revision")!=1||!m.getString("mainDolSha256").equals(DOL))return false;
            JSONObject expected=m.getJSONObject("generatedFiles");if(expected.length()<40||expected.length()>4096)return false;
            long total=0;for(java.util.Iterator<String> keys=expected.keys();keys.hasNext();){String name=keys.next();File f=safe(output,name);total+=f.length();if(total>128*1024*1024||!hash(f).equals(expected.getString(name)))return false;}
            if(disc!=null){JSONObject original=m.getJSONObject("sourceFiles");List<File> files=sources(disc);if(original.length()!=files.size())return false;for(File f:files)if(!hash(f).equals(original.getString(relative(disc,f))))return false;}
            return true;
        }catch(CancellationException cancelled){throw cancelled;}catch(Exception invalid){return false;}
    }
    private static File safe(File root,String relative)throws IOException {
        File f=new File(root,relative);
        if(new File(relative).isAbsolute()||relative.contains("\\")||!f.getCanonicalFile().toPath().startsWith(root.getCanonicalFile().toPath())||Files.isSymbolicLink(f.toPath()))throw new IOException("Unsafe Brawl resource path");
        for(String part:relative.split("/",-1))if(part.isEmpty()||part.equals(".")||part.equals(".."))throw new IOException("Unsafe Brawl resource path");
        return f;
    }
    private static String relative(File root,File file)throws IOException {return root.getCanonicalFile().toPath().relativize(file.getCanonicalFile().toPath()).toString().replace('\\','/');}
    private static String hash(File file)throws Exception {
        checkCancelled();
        if(!file.isFile()||Files.isSymbolicLink(file.toPath())||file.length()>64*1024*1024)throw new IOException("Missing or oversized Brawl resource");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(FileInputStream in=new FileInputStream(file)){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){checkCancelled();digest.update(buffer,0,n);}}
        StringBuilder text=new StringBuilder();for(byte b:digest.digest())text.append(String.format(Locale.ROOT,"%02x",b&255));return text.toString();
    }
}
