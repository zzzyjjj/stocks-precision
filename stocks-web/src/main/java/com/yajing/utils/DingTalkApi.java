package com.yajing.utils;

import com.dingtalk.api.DefaultDingTalkClient;
import com.dingtalk.api.DingTalkClient;
import com.dingtalk.api.request.OapiRobotSendRequest;
import com.dingtalk.api.response.OapiRobotSendResponse;
import com.taobao.api.ApiException;
import com.yajing.entity.USStockMsg;
import org.apache.commons.codec.binary.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/3/30 18:52
 */
@Service
public class DingTalkApi {

    @Value("${dingding.token}")
    private String customRobotToken;

    @Value("${dingding.userid}")
    public String userId;

    @Value("${dingding.secret}")
    public String secret;

    public DingTalkApi() {
    }

    public DingTalkApi(String customRobotToken, String userId, String secret) {
        this.customRobotToken = customRobotToken;
        this.userId = userId;
        this.secret = secret;
    }

    public String formatStockInfo(USStockMsg stockMsg) {
        return "📌 代码：" + stockMsg.getStockCode() + "\n" +
                "📅 时间：" + stockMsg.getPubDateBj() + "\n" +
                "📰 标题（英文）：" + stockMsg.getTitle() + "\n" +
                "📰 标题（中文）：" + stockMsg.getTitleZh() + "\n" +
                "🏷️ 标签：" + stockMsg.getTags() + "\n" +
                "📊 统计：24小时异动=" + stockMsg.getCounts24Hour() + "次; " +
                "3天内异动=" + stockMsg.getCounts3Day() + "次; " +
                "1周内异动=" + stockMsg.getCounts1Week() + "次";
    }

    public String formatStockInfoFromList(List<USStockMsg> stocks) {
        return stocks.stream().map(this::formatStockInfo).collect(Collectors.joining("\n\n----------\n\n"));
    }

    public void sendMessage(String textContent){
        try {
            Long timestamp = System.currentTimeMillis();
            System.out.println(timestamp);
            String stringToSign = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes("UTF-8"), "HmacSHA256"));
            byte[] signData = mac.doFinal(stringToSign.getBytes("UTF-8"));
            String sign = URLEncoder.encode(new String(Base64.encodeBase64(signData)),"UTF-8");
            System.out.println(sign);

            //sign字段和timestamp字段必须拼接到请求URL上，否则会出现 310000 的错误信息
            DingTalkClient client = new DefaultDingTalkClient("https://oapi.dingtalk.com/robot/send?sign="+sign+"&timestamp="+timestamp);
            OapiRobotSendRequest req = new OapiRobotSendRequest();
            /**
             * 发送文本消息
             */
            //定义文本内容
            OapiRobotSendRequest.Text text = new OapiRobotSendRequest.Text();
            text.setContent(textContent);
            //定义 @ 对象
            OapiRobotSendRequest.At at = new OapiRobotSendRequest.At();
            at.setAtUserIds(Arrays.asList(userId));
            //设置消息类型
            req.setMsgtype("text");
            req.setText(text);
            req.setAt(at);
            OapiRobotSendResponse rsp = client.execute(req, customRobotToken);
            System.out.println(rsp.getBody());
        } catch (ApiException e) {
            e.printStackTrace();
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } catch (InvalidKeyException e) {
            throw new RuntimeException(e);
        }
    }


}
