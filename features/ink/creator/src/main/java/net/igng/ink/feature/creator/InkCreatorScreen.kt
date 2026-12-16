package net.igng.ink.feature.creator
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import net.igng.core.designsystem.*
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import androidx.compose.ui.platform.LocalContext
private data class CreatorWork(val id: Int, val title: String, val type: String, val version: Int)
@Composable fun InkCreatorScreen(container: InkAppContainer, onBack: () -> Unit) {
 val repo=container.creatorRepository; var works by remember{mutableStateOf<List<CreatorWork>>(emptyList())}; var loading by remember{mutableStateOf(true)}; var error by remember{mutableStateOf<String?>(null)}; var selected by remember{mutableStateOf<CreatorWork?>(null)}
 LaunchedEffect(repo){ if(repo==null){loading=false;error="请先登录";return@LaunchedEffect};when(val r=repo.query("works")){is ApiResult.Success->{works=r.data["result"]?.jsonObject?.get("works")?.jsonArray.orEmpty().mapNotNull{val x=it.jsonObject;val id=x["id"]?.jsonPrimitive?.intOrNull?:return@mapNotNull null;CreatorWork(id,x["metadata"]?.jsonObject?.get("title")?.jsonPrimitive?.content.orEmpty().ifBlank{"未命名作品"},x["type"]?.jsonPrimitive?.content.orEmpty(),x["version"]?.jsonPrimitive?.intOrNull?:1)};loading=false};is ApiResult.Failure->{loading=false;error=r.error.message}}}
 if (selected != null) { InkCreatorEditor(container, selected!!, onBack = { selected = null }); return }
 Column(Modifier.fillMaxSize().statusBarsPadding()){IgngTopBar(title = "创作中心", subtitle = "手机端继续写作与上传", onBack = onBack);when{loading->IgngLoadingCenter(true);error!=null->IgngErrorTile(error!!,{});works.isEmpty()->IgngEmptyTile("还没有作品","创建作品后可在手机上继续创作。");else->LazyColumn(contentPadding=rememberIgngPageContentPadding(top=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){items(works,key={it.id}){w->IgngInteractiveTile({selected=w},Modifier.fillMaxWidth()){Text(w.title,style=IgngTheme.type.cardTitle,color=IgngTheme.colors.textPrimary,maxLines=1,overflow=TextOverflow.Ellipsis);Text((if(w.type=="GALLERY")"漫画" else "小说")+" · 版本 "+w.version,style=IgngTheme.type.meta,color=IgngTheme.colors.textSecondary)}}}}}}
@Composable private fun InkCreatorEditor(container:InkAppContainer,work:CreatorWork,onBack:()->Unit){
 val repo=container.creatorRepository?:return;val scope=rememberCoroutineScope();val context=LocalContext.current;var nodeId by remember{mutableStateOf<String?>(null)};var nodeVersion by remember{mutableStateOf(1)};var title by remember{mutableStateOf("")};var text by remember{mutableStateOf("")};var status by remember{mutableStateOf("正在加载草稿…")};val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->if(work.type=="GALLERY" && uris.isNotEmpty()) scope.launch{uris.forEachIndexed{index,uri->val bytes=context.contentResolver.openInputStream(uri)?.use{it.readBytes()}?:return@forEachIndexed;repo.uploadImage("page_"+index+".jpg",context.contentResolver.getType(uri)?:"image/jpeg",bytes)};status="已加入上传队列 · "+uris.size+" 张"}};
 LaunchedEffect(work.id){when(val r=repo.query("draft",work.id)){is ApiResult.Success->{val d=r.data["result"]?.jsonObject?:buildJsonObject{};val f=d["nodes"]?.jsonArray?.firstOrNull()?.jsonObject;nodeId=f?.get("id")?.jsonPrimitive?.content;nodeVersion=f?.get("version")?.jsonPrimitive?.intOrNull?:1;title=f?.get("name")?.jsonPrimitive?.content.orEmpty();text=f?.get("blocks")?.jsonArray.orEmpty().joinToString("\n\n"){b->b.jsonObject["runs"]?.jsonArray.orEmpty().joinToString(""){it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()}};status="已同步"};is ApiResult.Failure->status=r.error.message}}
 Column(Modifier.fillMaxSize().statusBarsPadding()){Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){IconButton(onBack){Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回")};Text(work.title,Modifier.weight(1f),style=IgngTheme.type.cardTitle,fontWeight=FontWeight.SemiBold);Icon(Icons.Outlined.CloudDone,null,tint=IgngTheme.colors.accent);if(work.type=="GALLERY") IgngButton(text="上传图片",onClick={picker.launch("image/*")},style=IgngButtonStyle.Secondary);IgngButton(text = "送审", onClick = { scope.launch { nodeId?.let { repo.submit(work.id,work.version,listOf(it)) }; status="已提交审核" } }, style = IgngButtonStyle.Primary, icon = Icons.Outlined.Send)};Text(status,style=IgngTheme.type.meta,color=IgngTheme.colors.textSecondary,modifier=Modifier.padding(horizontal=20.dp));BasicTextField(title,{title=it},textStyle=IgngTheme.type.pageTitle.copy(color=IgngTheme.colors.textPrimary),modifier=Modifier.fillMaxWidth().padding(20.dp));BasicTextField(text,{v->text=v;status="已保存到本机 · 等待同步";if(work.type!="GALLERY") scope.launch{kotlinx.coroutines.delay(700);val id=nodeId?:return@launch;val node=buildJsonObject{put("id",id);put("kind","CHAPTER");put("space","BODY");put("name",title);put("formatVersion",2);put("blocks",buildJsonArray{v.split("\n\n").forEachIndexed{i,p->add(buildJsonObject{put("id","and_"+id+"_"+i);put("type","text");put("runs",buildJsonArray{add(buildJsonObject{put("text",p);put("marks",buildJsonObject{})})})})}})};when(repo.saveNode(work.id,id,nodeVersion,node)){is ApiResult.Success->{nodeVersion++;status="已同步"};is ApiResult.Failure->{status="同步失败 · 请重试"}}}},textStyle=IgngTheme.type.body.copy(color=IgngTheme.colors.textPrimary),modifier=Modifier.fillMaxSize().padding(20.dp))}}
