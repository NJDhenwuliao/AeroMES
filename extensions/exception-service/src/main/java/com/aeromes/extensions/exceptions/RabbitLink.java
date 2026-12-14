package com.aeromes.extensions.exceptions;
import com.rabbitmq.client.*;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/** One channel owned by the scheduled worker. No business transaction waits for the broker. */
@Component public class RabbitLink {
 public static final String EXCHANGE="aeromes.ext.supply.v1", QUEUE="aeromes.ext.exceptions.supply.v1", DEAD_EXCHANGE="aeromes.ext.dead.v1", DEAD_QUEUE="aeromes.ext.exceptions.dead.v1";
 final boolean enabled;final ConnectionFactory factory=new ConnectionFactory();
 Connection connection;Channel channel;final AtomicBoolean returned=new AtomicBoolean();
 volatile String state="DISABLED";
 public RabbitLink(@Value("${messaging.enabled:false}")boolean enabled,@Value("${messaging.port:5673}")int port,
  @Value("${messaging.user:aeromes_ext}")String user,@Value("${messaging.password:}")String password,
  @Value("${messaging.vhost:aeromes_ext}")String vhost){
  this.enabled=enabled;state=enabled?"DISCONNECTED":"DISABLED";
  factory.setHost("127.0.0.1");factory.setPort(port);factory.setUsername(user);factory.setPassword(password);factory.setVirtualHost(vhost);
  factory.setConnectionTimeout(2000);factory.setHandshakeTimeout(3000);factory.setRequestedHeartbeat(10);factory.setAutomaticRecoveryEnabled(false);
 }
 synchronized Channel open()throws Exception{
  if(!enabled)throw new IllegalStateException("Messaging disabled");
  if(channel!=null&&channel.isOpen())return channel;
  close();connection=factory.newConnection("aeromes-extension");channel=connection.createChannel();
  channel.exchangeDeclare(EXCHANGE,"fanout",true);
  channel.exchangeDeclare(DEAD_EXCHANGE,"fanout",true);
  // Reject overflow instead of silently dropping old events. Large bodies are blocked by the broker.
  var args=java.util.Map.<String,Object>of("x-max-length-bytes",64*1024*1024,"x-overflow","reject-publish");
  channel.queueDeclare(QUEUE,true,false,false,args);channel.queueBind(QUEUE,EXCHANGE,"");
  channel.queueDeclare(DEAD_QUEUE,true,false,false,args);channel.queueBind(DEAD_QUEUE,DEAD_EXCHANGE,"");
  channel.basicQos(1);channel.confirmSelect();channel.addReturnListener(r->returned.set(true));state="CONNECTED";return channel;
 }
 synchronized void publish(String exchange,String messageId,byte[] body)throws Exception{publishTo(exchange,"",messageId,body);}
 synchronized void publishTo(String exchange,String route,String messageId,byte[] body)throws Exception{
  try{Channel c=open();returned.set(false);
   c.basicPublish(exchange,route,true,new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("application/json").contentEncoding("UTF-8").messageId(messageId).build(),body);
   c.waitForConfirmsOrDie(3000);if(returned.get())throw new IllegalStateException("UNROUTABLE");state="CONNECTED";
  }catch(Exception e){state="UNAVAILABLE";close();throw e;}
 }
 synchronized GetResponse next()throws Exception{return open().basicGet(QUEUE,false);}
 synchronized void ack(long tag)throws Exception{channel.basicAck(tag,false);}
 synchronized void requeue(long tag)throws Exception{channel.basicNack(tag,false,true);}
 @PreDestroy public synchronized void close(){
  try{if(channel!=null)channel.close();}catch(Exception ignored){}try{if(connection!=null)connection.close();}catch(Exception ignored){}channel=null;connection=null;
 }
 byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
}
