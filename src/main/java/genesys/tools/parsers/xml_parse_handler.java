package genesys.tools.parsers;

/* loaded from: pmss.jar:org/create/logic/parsers/xml_parse_handler.class */
public class xml_parse_handler {

    public static String message_tag_contents = null;;
    public static String message_attr_contents = null;

    public static String xml_closed_tag_parser(String tag_name, String parse_this) {
        String[] tag_collect = parse_this.split("<" + tag_name + ">");
        for (String item_count : tag_collect) {
            message_tag_contents = item_count.split("</" + tag_name + ">")[0];
        }
        return message_tag_contents;
    }

    public static String xml_open_tag_parser(String tag_name, String parse_this) {
        String[] tag_collect = parse_this.split("<" + tag_name);
        for (String item_count : tag_collect) {
            message_tag_contents = item_count.split("</" + tag_name + ">")[0];
        }
        return message_tag_contents;
    }

    public static String xml_iq_head_parser(String tag_name, String parse_this) {
        String[] tag_collect = parse_this.split("<" + tag_name);
        for (String item_count : tag_collect) {
            message_tag_contents = item_count.split(">")[0];
        }
        return message_tag_contents;
    }

    public static String xml_attribute_parser(String attribute_name, String parse_this) {
        String[] tag_collect = parse_this.split(attribute_name + "=\"");
        for (String str : tag_collect) {
            message_attr_contents = str.split("\"")[0];
        }
        return message_attr_contents;
    }

}