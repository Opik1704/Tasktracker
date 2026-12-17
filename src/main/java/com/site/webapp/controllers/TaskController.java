package com.site.webapp.controllers;

import com.site.webapp.dto.TaskCreateDto;
import com.site.webapp.dto.TaskUpdateDto;
import com.site.webapp.exception.task.InvalidTaskDeadlineException;
import com.site.webapp.models.Task;
import com.site.webapp.models.User;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.TaskService;
import com.site.webapp.service.TeamService;
import com.site.webapp.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;

@Controller
public class TaskController extends LoggingController{
    private static final Set<String> TASK_LIST_PATHS = Set.of("/all-tasks", "/user-tasks", "/favorites");

    private final TaskService taskService;
    private final UserService userService;
    private final TeamService teamService;

    @Value("${app.workload.max-active-tasks:5}")
    private int maxActiveTasks;

    public TaskController(TaskService taskService, UserService userService,
                          TeamService teamService) {
        this.taskService = taskService;
        this.userService = userService;
        this.teamService = teamService;
    }

    @GetMapping("/all-tasks")
    public String allTasks(@RequestParam(defaultValue = "id") String sort,
                           @RequestParam(required = false) String search,
                           @AuthenticationPrincipal CustomUserDetails currentUser,
                           Model model){

        log.info("Пользователь,запросил список всех задач");
        log.debug("Параметры: sort = {}",sort);

        if (currentUser == null) return "redirect:/authorization";

        List<Task> tasks = taskService.getAllTasks(sort, search, currentUser);

        model.addAttribute("tasks", tasks);
        model.addAttribute("users",userService.allUsers());
        model.addAttribute("currentSort", sort);
        model.addAttribute("search",search);
        model.addAttribute("favoriteTasks", taskService.getSortedFavorites(currentUser, null));
        model.addAttribute("teams", teamService.getUserTeams(currentUser.getId()));
        if (!model.containsAttribute("taskCreateDto")) {
            model.addAttribute("taskCreateDto", new TaskCreateDto());
        }

        return "all_tasks";

    }

    @PostMapping("/all-tasks")
    public String addTask(@Valid TaskCreateDto taskForm,
                          BindingResult bindingResult,
                          @RequestParam(value = "files", required = false) List<MultipartFile> files,
                          @AuthenticationPrincipal CustomUserDetails currentUser,
                          Model model) throws IOException {

        if (bindingResult.hasErrors()) {
            log.warn("Ошибки валидации при создании задачи");
            return allTasks("id", null, currentUser, model);
        }

        Task savedTask;
        try {
            savedTask = taskService.createTaskWithAttachments(taskForm, files, currentUser);
        } catch (InvalidTaskDeadlineException exception) {
            bindingResult.rejectValue("deadline", "Past", exception.getMessage());
            return allTasks("id", null, currentUser, model);
        }

        log.info("Задача ID {} успешно создана", savedTask.getId());
        return "redirect:/all-tasks";

    }

    @GetMapping(value = "/all-tasks/check-workload/{userId}", produces = "text/plain;charset=UTF-8")
    @ResponseBody
    public String checkArtistLoad(@PathVariable Long userId) {
        long activeTasks = userService.getActiveTaskCount(userId);
        return activeTasks >= maxActiveTasks
                ? "Внимание: у исполнителя уже " + activeTasks + " активных задач"
                : "";
    }

    @PostMapping("/all-tasks/update")
    public String updateTask(@Valid TaskUpdateDto taskForm,
                             BindingResult bindingResult,
                             @RequestParam(value = "returnUrl", required = false) String returnUrl,
                             @RequestParam(value = "files", required = false) List<MultipartFile> files,
                             @RequestParam(defaultValue = "id_asc") String sort,
                             @AuthenticationPrincipal CustomUserDetails currentUser,
                             RedirectAttributes redirectAttributes) throws IOException {

        String finalRedirect = isSafeRelativePath(returnUrl) ? returnUrl : "/all-tasks";

        if (bindingResult.hasErrors()) {
            log.warn("Ошибки валидации при обновлении задачи ID {}", taskForm.getId());
            return "redirect:" + finalRedirect + (finalRedirect.contains("?") ? "&" : "?") + "error=validation";
        }

        Task task = new Task(taskForm.getTitle(), taskForm.getPriority(), taskForm.getArtistId(),
                null, taskForm.getDeadline(), taskForm.getStatus(), taskForm.getComment());
        task.setId(taskForm.getId());
        task.setVersion(taskForm.getVersion());
        try {
            taskService.updateTaskWithAttachments(task, files, currentUser);
        } catch (InvalidTaskDeadlineException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
            return "redirect:" + finalRedirect;
        }

        log.info("Задача ID {} успешно обновлена пользователем {}", task.getId(), currentUser.getUsername());
        return "redirect:" + finalRedirect;

    }

    @PostMapping("/all-tasks/delete/{id}")
    public String deleteTask(@PathVariable Long id,
                             @RequestParam(value = "returnUrl", required = false) String returnUrl,
                             @RequestParam(defaultValue = "id_asc") String sort,
                             @AuthenticationPrincipal CustomUserDetails currentUser,
                             RedirectAttributes redirectAttributes
    ){
        log.info("Пользователь {} перемещает задачу ID {} в корзину", currentUser.getUsername(), id);
        taskService.softDeleteTask(id, currentUser);

        if (isTaskListPath(returnUrl)) {
            return "redirect:" + returnUrl;
        }

        redirectAttributes.addAttribute("sort", sort);
        return "redirect:/all-tasks";
    }

    @GetMapping("/trash")
    public String trash(
                        @AuthenticationPrincipal CustomUserDetails currentUser,
                        Model model){
        if (currentUser == null) return "redirect:/authorization";
        log.info("Пользователь {} открыл корзину", currentUser.getUsername());
        List<Task> trashTasks = taskService.getTrashTasks(currentUser.getId(), currentUser);

        model.addAttribute("tasks", trashTasks);
        model.addAttribute("canPermanentlyDelete", currentUser.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")
                        || authority.getAuthority().equals("TASK_DELETE_PERMANENT")));

        return "trash";
    }

    @PostMapping("/trash/restore/{id}")
    public String restoreTask(@PathVariable Long id,
                              @AuthenticationPrincipal CustomUserDetails currentUser){
        if (currentUser == null) return "redirect:/authorization";
        log.info("Восстановление задачи ID {} из корзины пользователем {}", id, currentUser.getUsername());
        taskService.restoreTask(id, currentUser);
        return "redirect:/trash";
    }

    @PostMapping("/trash/hard-delete/{id}")
    public String hardDeleteTask(@PathVariable Long id,
                                 @AuthenticationPrincipal CustomUserDetails currentUser) {

        log.info("Окончательное удаление задачи ID {} пользователем {}", id, currentUser.getUsername());
        taskService.hardDeleteTask(id, currentUser);

        return "redirect:/trash";
    }

    @GetMapping("/favorites")
    public String favorites(@RequestParam(required = false) String sort,
                            @AuthenticationPrincipal CustomUserDetails currentUser,
                            Model model) {
        if (currentUser == null) return "redirect:/authorization";

        log.info("Пользователь {} просматривает избранное (сортировка: {})", currentUser.getUsername(), sort);

        model.addAttribute("tasks", taskService.getSortedFavorites(currentUser, sort));
        model.addAttribute("users", userService.allUsers());
        model.addAttribute("pageTitle", "Избранные задачи");

        return "favorites";
    }

    @PostMapping("/favorites/toggle/{taskId}")
    public String toggleFavorite(@PathVariable Long taskId,
                                 @AuthenticationPrincipal CustomUserDetails currentUser,
                                 HttpServletRequest request) {
        if (currentUser == null) return "redirect:/authorization";


        log.info("Пользователь {} переключает избранное для задачи {}",currentUser.getUsername(), taskId);
        taskService.toggleFavorite(currentUser, taskId);

        return "redirect:" + favoriteReturnPath(request);
    }

    private String favoriteReturnPath(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (isTaskListPath(referer)) {
            return referer;
        }
        if (referer != null) {
            try {
                URI page = URI.create(referer);
                int port = page.getPort() >= 0 ? page.getPort() : (request.isSecure() ? 443 : 80);
                if (request.getScheme().equalsIgnoreCase(page.getScheme())
                        && request.getServerName().equalsIgnoreCase(page.getHost())
                        && request.getServerPort() == port && page.getRawUserInfo() == null
                        && page.getRawPath().startsWith(request.getContextPath() + "/")) {
                    String path = page.getRawPath().substring(request.getContextPath().length());
                    String query = page.getRawQuery();
                    String returnUrl = query == null ? path : path + "?" + query;
                    if (isTaskListPath(returnUrl)) {
                        return returnUrl;
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Некорректный Referer: возвращаем на общий список.
            }
        }
        return "/all-tasks";
    }

    private boolean isTaskListPath(String returnUrl) {
        if (!isSafeRelativePath(returnUrl)) {
            return false;
        }
        try {
            URI target = URI.create(returnUrl);
            return target.getRawFragment() == null && TASK_LIST_PATHS.contains(target.getRawPath());
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    @GetMapping("/user-tasks")
    public String userTasks(@RequestParam(defaultValue = "id_asc") String sort,
                            @RequestParam(required = false) String search,
                            @AuthenticationPrincipal CustomUserDetails currentUser,
                            Model model){

        if (currentUser == null) return "redirect:/authorization";

        log.info("Запрос задачей пользователя {}",currentUser.getUsername());

        List<Task> tasks = taskService.getAllUserTasks(currentUser, sort, search);
        List<User> allUsers = userService.allUsers();

        model.addAttribute("tasks", tasks);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("currentSort",sort);
        model.addAttribute("search",search);
        model.addAttribute("users", allUsers);
        model.addAttribute("teams", teamService.getUserTeams(currentUser.getId()));
        return "user_tasks";

    }
}
